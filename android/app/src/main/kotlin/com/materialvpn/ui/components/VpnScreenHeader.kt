package com.materialvpn.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.materialvpn.ui.theme.Dimens

/** A screen-level title with heading semantics and the shared page insets. */
@Composable
fun VpnScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(
                    start = Dimens.ScreenHorizontalPadding,
                    top = Dimens.ScreenTopPadding,
                    end = Dimens.ScreenHorizontalPadding,
                    bottom = Dimens.HeaderBottomPadding,
                ).semantics { heading() },
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
        )
    }
}
