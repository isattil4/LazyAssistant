package satti.ibraheem.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.ui.theme.PulseCyan

/**
 * Shared 1-tap Wi-Fi IP rebind button shown on offline surfaces so non-technical users
 * can reconnect when switching SSIDs or after a router DHCP lease change without creating
 * a duplicate PC profile.
 */
@Composable
fun FindMovedPcButton(
    isSearching: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp,
    fontSize: TextUnit = 12.sp
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = !isSearching,
        shape = RoundedCornerShape(cornerRadius),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = PulseCyan.copy(alpha = 0.18f),
            contentColor = PulseCyan
        ),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag(testTag)
    ) {
        if (isSearching) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = PulseCyan,
                strokeWidth = 2.dp
            )
        } else {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = stringResource(
                if (isSearching) R.string.dashboard_finding_moved_pc
                else R.string.dashboard_find_moved_pc
            ),
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = fontSize,
                fontWeight = FontWeight.Bold
            )
        )
    }
}
