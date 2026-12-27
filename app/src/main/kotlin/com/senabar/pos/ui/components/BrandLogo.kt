package com.senabar.pos.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import com.senabar.pos.R

private val BrandLogoBackdrop = Color(0xFF1A1D24)

/**
 * Reusable SENA-BAR v2.0 neon brand mark backed by dark charcoal (#1A1D24)
 * with crisp rounded-corner clipping and ContentScale.Crop framing.
 */
@Composable
fun BrandLogo(
  size: Dp,
  cornerRadius: Dp,
  modifier: Modifier = Modifier,
  contentDescription: String = "SENA-BAR Logo"
) {
  val shape = RoundedCornerShape(cornerRadius)
  Box(
    modifier = modifier
      .size(size)
      .clip(shape)
      .background(BrandLogoBackdrop)
  ) {
    Image(
      painter = painterResource(id = R.drawable.brand_logo),
      contentDescription = contentDescription,
      contentScale = ContentScale.Crop,
      modifier = Modifier.fillMaxSize()
    )
  }
}
