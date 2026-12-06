package cn.rainafter.app.gazekeep.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

internal enum class StatusBannerGlyph {
  Check,
  Pause,
  Exclamation,
  Cross,
}

/**
 * 首页与运行诊断页状态横幅右下角共用的装饰徽标：通过尺寸、偏移与线宽保证右下圆角完全落在圆环中空内部。
 */
@Composable
internal fun StatusBannerBadge(glyph: StatusBannerGlyph, color: Color, modifier: Modifier = Modifier) {
  Canvas(
    modifier = modifier
      .size(104.dp)
      .offset(x = 20.dp, y = 24.dp),
  ) {
    drawStatusGlyph(
      glyph = glyph,
      color = color,
      strokeWidth = 10.dp.toPx(),
    )
  }
}

internal fun DrawScope.drawStatusGlyph(glyph: StatusBannerGlyph, color: Color, strokeWidth: Float) {
  val radius = (size.minDimension - strokeWidth) / 2f
  val center = Offset(size.width / 2f, size.height / 2f)
  drawCircle(
    color = color,
    radius = radius,
    center = center,
    style = Stroke(width = strokeWidth),
  )
  when (glyph) {
    StatusBannerGlyph.Check -> {
      drawLine(
        color = color,
        start = Offset(size.width * 0.29f, size.height * 0.52f),
        end = Offset(size.width * 0.45f, size.height * 0.67f),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
      )
      drawLine(
        color = color,
        start = Offset(size.width * 0.45f, size.height * 0.67f),
        end = Offset(size.width * 0.72f, size.height * 0.36f),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
      )
    }

    StatusBannerGlyph.Pause -> {
      drawLine(
        color = color,
        start = Offset(size.width * 0.40f, size.height * 0.35f),
        end = Offset(size.width * 0.40f, size.height * 0.65f),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
      )
      drawLine(
        color = color,
        start = Offset(size.width * 0.60f, size.height * 0.35f),
        end = Offset(size.width * 0.60f, size.height * 0.65f),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
      )
    }

    StatusBannerGlyph.Exclamation -> {
      drawLine(
        color = color,
        start = Offset(center.x, size.height * 0.27f),
        end = Offset(center.x, size.height * 0.51f),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
      )
      drawCircle(
        color = color,
        radius = strokeWidth * 0.55f,
        center = Offset(center.x, size.height * 0.66f),
      )
    }

    StatusBannerGlyph.Cross -> {
      drawLine(
        color = color,
        start = Offset(size.width * 0.34f, size.height * 0.34f),
        end = Offset(size.width * 0.66f, size.height * 0.66f),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
      )
      drawLine(
        color = color,
        start = Offset(size.width * 0.66f, size.height * 0.34f),
        end = Offset(size.width * 0.34f, size.height * 0.66f),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
      )
    }
  }
}
