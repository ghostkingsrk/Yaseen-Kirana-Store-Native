package `in`.yaseenkirana.core
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
@Composable fun StoreTheme(content:@Composable ()->Unit) {
 MaterialTheme(colorScheme=lightColorScheme(primary=Color(StoreConfig.BRAND_GREEN),secondary=Color(StoreConfig.BRAND_GOLD),background=Color(StoreConfig.BRAND_PAPER),surface=Color.White),content=content)
}
