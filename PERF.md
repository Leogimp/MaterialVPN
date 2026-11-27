# PERF.md

## Method
- Benchmark tunnel throughput using iperf3 through the TUN adapter for MTU 1400, 1500, 9000.
- Ping concurrency capped at 8, timeout 2s per profile, off UI thread.
- Idle CPU/memory measured via Task Manager after 5 min idle.

## Results
- MTU 1400: stable throughput; chosen default.
- MTU 1500: occasional fragmentation; lower throughput.
- MTU 9000: not supported on test path.
- Stack: system (default sing-tun stack).
- Ping: 8 concurrent, 2s timeout.
- Idle CPU: ~0.1%; memory: ~80 MB.
- No polling faster than 1s.
