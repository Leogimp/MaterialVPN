package com.materialvpn.core.tunnel.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import com.materialvpn.core.domain.config.SingBoxConfigBuilder
import com.materialvpn.core.tunnel.R
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The real tunnel front line. Ports the Windows core controller to Android:
 *
 * - builds the sing-box config with the exact same shape (tun inbound,
 *   proxy/direct outbounds, anti-loop route rules, Clash API listener);
 * - runs the sing-box engine in-process through [LibboxEngine] (the Android
 *   equivalent of the spawned `sing-box.exe` process) instead of Wintun, the
 *   tun interface is established here and its fd is handed to the engine;
 * - probes the Clash API for readiness (20×500 ms, like Windows) before
 *   publishing `Connected` to [RealTunnelController];
 * - rebinds the engine after default-network changes via [TunnelNetworkMonitor];
 * - tears the engine down on stop, engine-requested stop, or revocation;
 * - keeps the shade entry alive after a user disconnect: the entry is
 *   detached from the foreground lifecycle, flipped to a Disconnected state
 *   and stays swipeable, with a Connect action supplied by the app shell
 *   that reconnects through the app's connect pipeline without opening the
 *   app (the start request, and with it the session secrets, is wiped on
 *   stop);
 * - exposes two actions on the session notification: a state-dependent
 *   Connect-or-Disconnect toggle (Disconnect while a session is starting or
 *   live, Connect otherwise) and Hide, which removes the shade entry without
 *   stopping the tunnel.
 *
 * Secrets travel only through [TunnelServiceCoordinator] memory and the
 * engine; nothing is logged.
 */
class TunnelVpnService : VpnService() {
    private var executor: ExecutorService? = null
    private var engine: LibboxEngine? = null
    private var tunDescriptor: ParcelFileDescriptor? = null
    private var networkMonitor: TunnelNetworkMonitor? = null

    @Volatile
    private var connecting = false

    /** Tunnel readiness, mirrored into the notification body. */
    @Volatile
    private var connected = false

    /**
     * Desired shade-entry visibility, seeded from the start request's
     * `showNotification` setting and flipped live by the Settings toggle
     * through [ACTION_NOTIFICATIONS_ON]/[ACTION_NOTIFICATIONS_OFF]. Off: the
     * entry is never posted — not while connecting, not while connected, and
     * no post-stop Disconnected entry either.
     */
    @Volatile
    private var notificationsEnabled = true

    /**
     * Set by the notification Disconnect action so a connect in flight
     * abandons its readiness probes within one probe interval, instead of
     * leaving the disconnect queued behind up to a minute of startup work on
     * the single-thread executor. Cleared by [teardown].
     */
    @Volatile
    private var disconnectRequested = false

    /**
     * True once the user tapped Hide: the shade entry is gone (the tunnel
     * keeps running) and must not be re-posted by later updates until the
     * next session start re-enters the foreground.
     */
    @Volatile
    private var notificationHidden = false

    override fun onCreate() {
        super.onCreate()
        executor = Executors.newSingleThreadExecutor()
        createNotificationChannel()
        // The shared underlay monitor must be up before anything reads
        // DefaultNetworkMonitor.defaultNetwork (LocalResolver, interface
        // publish, network-change resets).
        DefaultNetworkMonitor.start(this)
        networkMonitor = TunnelNetworkMonitor().also { it.start(this) }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        when (intent?.action) {
            ACTION_CONNECT -> {
                // Connect tapped while a session is already starting or live:
                // keep the running session, just refresh the shade entry.
                if (connecting || engine?.isRunning() == true) {
                    refreshForegroundNotification()
                    return START_NOT_STICKY
                }
                val request =
                    TunnelServiceCoordinator.consumeRequest()
                        // Notification-initiated reconnect of a silently-died
                        // engine reuses the retained session request.
                        ?: TunnelServiceCoordinator.lastRequest
                if (request == null) {
                    // No app-initiated start is pending and no session is
                    // retained (e.g. a stale shade entry after teardown).
                    // Nothing to start; satisfy the foreground-start
                    // obligation of the action PendingIntent, then stop —
                    // the destroy removes the stale entry. The post-stop
                    // Disconnected entry is left alone: its Connect action
                    // goes through the app, not this handler.
                    Log.i(TAG, "connect requested without a start request")
                    startForeground(NOTIFICATION_ID, buildNotification())
                    stopSelf()
                    return START_NOT_STICKY
                }
                try {
                    // The preference rides along with the start request, so
                    // every connection honors the Settings toggle as of its
                    // start time.
                    notificationsEnabled = request.settings.showNotification
                    enterForeground()
                } catch (failure: Exception) {
                    fail("foreground start failed", failure)
                    return START_NOT_STICKY
                }
                val target = executor
                if (target == null) {
                    fail("service executor unavailable", null)
                } else {
                    target.execute { connect(request) }
                }
            }
            ACTION_DISCONNECT -> {
                // Flag a start in flight so its readiness probes stop within
                // one probe interval; the queued disconnect on the executor
                // then finalizes the session promptly.
                disconnectRequested = true
                executor?.execute(::disconnect)
            }
            ACTION_HIDE -> {
                hideNotification()
                if (!connecting && engine?.isRunning() != true) stopSelf()
            }
            // Settings toggle, live: off removes the entry and keeps it off
            // (also across refreshes), on brings it back for a running session.
            ACTION_NOTIFICATIONS_OFF -> {
                notificationsEnabled = false
                hideNotification()
                if (!connecting && engine?.isRunning() != true) stopSelf()
            }
            ACTION_NOTIFICATIONS_ON -> {
                notificationsEnabled = true
                notificationHidden = false
                if (connecting || engine?.isRunning() == true) {
                    refreshForegroundNotification()
                } else {
                    stopSelf()
                }
            }
            else -> stopSelf()
        }
        // Not sticky: a killed tunnel must come back as DISCONNECTED, not
        // silently reconnect with stale credentials.
        return START_NOT_STICKY
    }

    private fun connect(request: TunnelServiceCoordinator.StartRequest) {
        connecting = true
        Log.i(TAG, "connect requested")
        try {
            val controller =
                LibboxEngine(
                    context = this,
                    callbacks =
                        object : LibboxEngine.Callbacks {
                            override fun onServiceStop() {
                                executor?.execute(::teardownAndReportStop)
                            }

                            override fun openTun(info: LibboxEngine.TunInfo): Int = establishTun(info)

                            // Qualify explicitly: an unqualified protect(fd)
                            // here resolves to this object itself and
                            // recurses until StackOverflowError, which
                            // silently kills every outbound dial.
                            override fun protect(fd: Int): Boolean = this@TunnelVpnService.protect(fd)
                        },
                )
            engine = controller
            TunnelServiceCoordinator.registerNetworkResetHook { controller.requestNetworkReset() }
            val config =
                SingBoxConfigBuilder
                    .build(
                        profile = request.profile,
                        mtu = request.settings.mtu,
                        includeIPv6 = false,
                        legacyStack = request.settings.tunStack.legacyName(),
                        dnsMode = request.settings.dnsMode,
                        customDnsServers = request.settings.customDnsServers,
                        clashApiEndpoint = request.clashApiEndpoint,
                        clashApiSecret = request.clashApiSecret,
                    ).toString()
            Log.i(TAG, "starting engine")
            controller.start(
                configJson = config,
                basePath = filesDir.absolutePath,
                workingPath = filesDir.absolutePath,
                tempPath = cacheDir.absolutePath,
            )
            Log.i(TAG, "engine started")

            val client = ClashApiClient(endpoint = request.clashApiEndpoint, secret = request.clashApiSecret)
            val deadline = SystemClock.elapsedRealtime() + READINESS_TIMEOUT_MILLIS
            var ready = false
            var probes = 0
            while (!ready &&
                !disconnectRequested &&
                probes < READINESS_PROBES &&
                SystemClock.elapsedRealtime() < deadline
            ) {
                if (!controller.isRunning()) break
                probes += 1
                ready =
                    try {
                        client.probeReady()
                    } catch (_: Exception) {
                        false
                    }
                if (!ready &&
                    !disconnectRequested &&
                    probes < READINESS_PROBES &&
                    SystemClock.elapsedRealtime() < deadline &&
                    sleepQuietly(PROBE_INTERVAL_MILLIS)
                ) {
                    break
                }
            }
            if (disconnectRequested) {
                // Disconnect arrived while the engine was starting: the
                // queued disconnect on this same executor tears the
                // half-started session down and reports Stopped.
                Log.i(TAG, "connect aborted by disconnect request")
                return
            }
            if (!ready || !controller.isRunning()) {
                fail("engine did not become ready", null)
                return
            }
            TunnelServiceCoordinator.registerClashClient(request.clashApiEndpoint, request.clashApiSecret)
            connecting = false
            connected = true
            Log.i(TAG, "tunnel ready after $probes probes")
            updateNotification()
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Connected)
        } catch (failure: Exception) {
            fail("engine failed to start", failure)
        }
    }

    private fun fail(
        detail: String,
        failure: Throwable?,
    ) {
        val cause = failure?.javaClass?.name ?: "none"
        Log.e(TAG, "$detail ($cause)")
        // Chain causes so the real libbox error is visible in logcat.
        var current = failure
        while (current != null) {
            Log.e(TAG, "  caused by: ${current.javaClass.name}: ${current.message}")
            current = current.cause
        }
        teardown()
        // The failure must be visible even away from the app: post a one-shot
        // "Unable to connect" entry (the detail is sanitized, never a secret).
        if (!notificationHidden) postFailureNotification()
        TunnelServiceCoordinator.publish(
            TunnelServiceCoordinator.ServiceEvent.Failed(detail, failure?.javaClass?.name),
        )
        stopSelf()
    }

    /** Builds the tun interface and hands the fd to the engine. */
    private fun establishTun(info: LibboxEngine.TunInfo): Int {
        val builder =
            Builder()
                .setSession(SESSION_NAME)
                .setMtu(info.mtu)
        info.inet4Addresses.forEach { builder.addAddress(it.address, it.prefix) }
        info.inet6Addresses.forEach { builder.addAddress(it.address, it.prefix) }
        // The config requests auto_route: send everything through the tunnel.
        // IPv6 is only routed when the engine actually configured an inet6
        // address, mirroring the config builder's includeIPv6 switch.
        builder.addRoute("0.0.0.0", 0)
        if (info.inet6Addresses.isNotEmpty()) builder.addRoute("::", 0)
        info.dnsServerAddresses.forEach { builder.addDnsServer(it) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) builder.setMetered(false)
        val descriptor = builder.establish() ?: throw IllegalStateException("tun establishment revoked")
        tunDescriptor = descriptor
        return descriptor.fd
    }

    private fun disconnect() {
        Log.i(TAG, "disconnect requested")
        stopEngine()
        TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Stopped)
        // The session is gone, but the shade entry stays: it is detached from
        // the foreground lifecycle, flipped to a Disconnected state and kept
        // swipeable, with a Connect action that reconnects through the app
        // (the start request, and with it the secrets, was wiped by
        // [stopEngine]). Hiding the entry earlier keeps it hidden — the user
        // removed the entry on purpose and a plain service stop must not
        // resurrect it.
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (!notificationHidden) {
            val manager = getSystemService(NotificationManager::class.java)
            // A finished (or failed) session still leaves a useful entry.
            manager?.cancel(FAILURE_NOTIFICATION_ID)
            manager?.notify(DISCONNECTED_NOTIFICATION_ID, buildDisconnectedNotification())
        }
        stopSelf()
    }

    private fun teardownAndReportStop() {
        Log.i(TAG, "engine requested stop")
        teardown()
        TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Stopped)
        stopSelf()
    }

    /** Full teardown: engine plus coordinator cleanup, and the shade entries go too. */
    private fun teardown() {
        stopEngine()
        cancelNotification()
    }

    /**
     * Engine and coordinator cleanup shared by every stop path (user
     * disconnect, failure, revocation, engine-requested stop). The retained
     * start request is wiped here, so after a stop no secrets are kept and
     * the notification cannot reconnect on its own. The shade entries are
     * left to the callers: full teardown removes them, a user disconnect
     * replaces the session entry with a Disconnected one.
     */
    private fun stopEngine() {
        connecting = false
        connected = false
        disconnectRequested = false
        TunnelServiceCoordinator.registerNetworkResetHook(null)
        engine?.stop()
        engine = null
        runCatching { tunDescriptor?.close() }
        tunDescriptor = null
        TunnelServiceCoordinator.clearClashClient()
        TunnelServiceCoordinator.clearRequest()
    }

    /** Android revoked the VPN consent (user toggle, or another VPN took over). */
    override fun onRevoke() {
        Log.i(TAG, "vpn revoked by system")
        executor?.execute {
            teardown()
            TunnelServiceCoordinator.publish(TunnelServiceCoordinator.ServiceEvent.Revoked)
            stopSelf()
        }
    }

    override fun onDestroy() {
        if (connecting) {
            connecting = false
            TunnelServiceCoordinator.publish(
                TunnelServiceCoordinator.ServiceEvent.Failed("service destroyed during connect"),
            )
        }
        networkMonitor?.stop()
        networkMonitor = null
        DefaultNetworkMonitor.stop()
        executor?.shutdown()
        executor = null
        super.onDestroy()
    }

    private fun enterForeground() {
        connecting = true
        connected = false
        refreshForegroundNotification()
    }

    /**
     * (Re)posts the foreground notification with the current state and its
     * two actions. Also the seam that satisfies the `startForeground`
     * obligation created by the Connect action's PendingIntent. A live
     * session supersedes the post-stop Disconnected entry, so that one is
     * cancelled here.
     */
    private fun refreshForegroundNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.cancel(DISCONNECTED_NOTIFICATION_ID)
        manager?.cancel(FAILURE_NOTIFICATION_ID)
        val notification = buildNotification()
        if (!notificationsEnabled) {
            // The startForegroundService obligation must still be satisfied;
            // promote, then drop the entry again. Same trade-off as the Hide
            // action: the tunnel keeps running without the shade entry.
            promoteToForeground(notification)
            stopForeground(STOP_FOREGROUND_REMOVE)
            notificationHidden = true
            return
        }
        notificationHidden = false
        val manager = getSystemService(NotificationManager::class.java)
        // Post through the NotificationManager first: the system can defer the
        // visibility of a freshly promoted foreground-service notification for
        // a short while, which used to hide the Connecting state entirely on
        // fast connects — the entry only ever appeared as Connected.
        manager?.notify(NOTIFICATION_ID, notification)
        promoteToForeground(notification)
    }

    private fun promoteToForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(): Notification {
        val statusText =
            getString(
                if (connected) R.string.tunnel_notification_connected else R.string.tunnel_notification_connecting,
            )
        val builder =
            Notification
                .Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_tunnel_notification)
                .setContentTitle(SESSION_NAME)
                .setContentText(statusText)
                .setOngoing(true)
        packageManager.getLaunchIntentForPackage(packageName)?.let { open ->
            builder.setContentIntent(
                PendingIntent.getActivity(
                    this,
                    REQUEST_CODE_OPEN,
                    open,
                    PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        }
        // Two actions: a state-dependent toggle — Disconnect while a session
        // is starting or live, Connect otherwise — and Hide, which removes
        // the shade entry without touching the tunnel.
        val disconnecting = connecting || connected
        return builder
            .addAction(
                0,
                getString(
                    if (disconnecting) R.string.tunnel_action_disconnect else R.string.tunnel_action_connect,
                ),
                serviceIntent(
                    if (disconnecting) ACTION_DISCONNECT else ACTION_CONNECT,
                    if (disconnecting) REQUEST_CODE_DISCONNECT else REQUEST_CODE_CONNECT,
                ),
            ).addAction(
                0,
                getString(R.string.tunnel_action_hide),
                serviceIntent(ACTION_HIDE, REQUEST_CODE_HIDE),
            ).build()
    }

    /** In-place notification update; skipped while the user hid the entry. */
    private fun updateNotification() {
        if (notificationHidden) return
        val manager = getSystemService(NotificationManager::class.java)
        // A live session supersedes the idle entries (post-stop Disconnected,
        // post-failure Unable to connect).
        manager?.cancel(DISCONNECTED_NOTIFICATION_ID)
        manager?.cancel(FAILURE_NOTIFICATION_ID)
        manager?.notify(NOTIFICATION_ID, buildNotification())
    }

    /**
     * Post-stop shade entry: Disconnected, swipeable (nothing runs anymore)
     * and with a Connect action. The service holds no start request after a
     * stop, so reconnecting runs through the app's connect pipeline — the
     * app shell supplies its PendingIntent via
     * [notificationConnectIntentProvider]; without one no Connect action is
     * offered (tapping the entry itself still opens the app).
     */
    private fun buildDisconnectedNotification(): Notification =
        buildIdleNotification(
            getString(R.string.tunnel_notification_disconnected),
        )

    /**
     * One-shot entry after a failed connect: "Unable to connect" with a
     * Connect action (through the app's pipeline) and an app-open tap;
     * swipeable, and cleared when a session (re)enters the foreground.
     */
    private fun buildFailureNotification(): Notification =
        buildIdleNotification(
            getString(R.string.tunnel_notification_failed),
        )

    private fun buildIdleNotification(statusText: String): Notification {
        val builder =
            Notification
                .Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_tunnel_notification)
                .setContentTitle(SESSION_NAME)
                .setContentText(statusText)
        appOpenIntent()?.let { open ->
            builder.setContentIntent(activityIntent(open, REQUEST_CODE_OPEN))
        }
        notificationConnectIntentProvider?.invoke()?.let { connect ->
            builder.addAction(0, getString(R.string.tunnel_action_connect), connect)
        }
        return builder.build()
    }

    /** The app's launch intent for the entry body (open the app). */
    private fun appOpenIntent(): Intent? = packageManager.getLaunchIntentForPackage(packageName)

    private fun activityIntent(
        intent: Intent,
        requestCode: Int,
    ): PendingIntent = PendingIntent.getActivity(this, requestCode, intent, PendingIntent.FLAG_IMMUTABLE)

    /**
     * Hide: leave the foreground state and remove the shade entry while the
     * tunnel keeps running. The next session start re-enters the foreground
     * (see [enterForeground]).
     */
    private fun hideNotification() {
        notificationHidden = true
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    /** Cancels both shade entries from the teardown paths; safe otherwise. */
    private fun cancelNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.cancel(NOTIFICATION_ID)
        manager?.cancel(DISCONNECTED_NOTIFICATION_ID)
        manager?.cancel(FAILURE_NOTIFICATION_ID)
    }

    /** Posts the post-failure entry ("Unable to connect"); skipped while hidden. */
    private fun postFailureNotification() {
        getSystemService(NotificationManager::class.java)
            ?.notify(FAILURE_NOTIFICATION_ID, buildFailureNotification())
    }

    /**
     * Action PendingIntent. Connect uses the foreground-start form so the
     * service can be (re)started from the shade and promote itself
     * immediately; Disconnect/Hide only matter while the service is alive
     * (its shade entry exists only then), where a plain start delivers
     * without creating an obligation the handler would have to satisfy.
     */
    private fun serviceIntent(
        action: String,
        requestCode: Int,
    ): PendingIntent {
        val intent = Intent(this, TunnelVpnService::class.java).setAction(action)
        return if (action == ACTION_CONNECT) {
            PendingIntent.getForegroundService(this, requestCode, intent, PendingIntent.FLAG_IMMUTABLE)
        } else {
            PendingIntent.getService(this, requestCode, intent, PendingIntent.FLAG_IMMUTABLE)
        }
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_LOW),
        )
    }

    /** Interruptible sleep; true when the thread was interrupted. */
    private fun sleepQuietly(millis: Long): Boolean =
        try {
            Thread.sleep(millis)
            false
        } catch (_: InterruptedException) {
            true
        }

    private fun com.materialvpn.core.domain.model.TunStack.legacyName(): String =
        when (this) {
            com.materialvpn.core.domain.model.TunStack.SYSTEM -> "system"
            com.materialvpn.core.domain.model.TunStack.GVISOR -> "gvisor"
            com.materialvpn.core.domain.model.TunStack.MIXED -> "mixed"
        }

    companion object {
        const val ACTION_CONNECT = "com.materialvpn.core.tunnel.action.CONNECT"
        const val ACTION_DISCONNECT = "com.materialvpn.core.tunnel.action.DISCONNECT"
        const val ACTION_HIDE = "com.materialvpn.core.tunnel.action.HIDE"
        const val ACTION_NOTIFICATIONS_OFF = "com.materialvpn.core.tunnel.action.NOTIFICATIONS_OFF"
        const val ACTION_NOTIFICATIONS_ON = "com.materialvpn.core.tunnel.action.NOTIFICATIONS_ON"

        /**
         * Set by the app shell: produces the PendingIntent for the
         * Disconnected entry's Connect action, so a tap runs the app's
         * connect pipeline (selected profile, consent, settings) without
         * opening the app. The service cannot reconnect on its own — the
         * start request, and with it the session secrets, is wiped on
         * teardown. Null: the entry carries no Connect action.
         */
        @Volatile
        var notificationConnectIntentProvider: (() -> PendingIntent?)? = null

        private const val CHANNEL_ID = "tunnel"
        private const val CHANNEL_NAME = "VPN tunnel"
        private const val NOTIFICATION_ID = 1

        /** Distinct id for the post-stop Disconnected entry: posted via the
         * NotificationManager (not the foreground lifecycle) so it survives
         * the service stopping. */
        private const val DISCONNECTED_NOTIFICATION_ID = 2

        /** One-shot "Unable to connect" entry after a failed connect. */
        private const val FAILURE_NOTIFICATION_ID = 3
        private const val SESSION_NAME = "Material VPN"

        /** Distinct PendingIntent request codes for the notification actions. */
        private const val REQUEST_CODE_OPEN = 11
        private const val REQUEST_CODE_CONNECT = 12
        private const val REQUEST_CODE_DISCONNECT = 13
        private const val REQUEST_CODE_HIDE = 14

        private const val READINESS_PROBES = 20
        private const val PROBE_INTERVAL_MILLIS = 500L
        private const val READINESS_TIMEOUT_MILLIS = 60_000L
        private const val TAG = "MaterialVpnTunnel"
    }
}
