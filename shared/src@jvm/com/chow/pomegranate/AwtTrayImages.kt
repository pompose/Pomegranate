package com.chow.pomegranate

import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Dimension
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.image.BufferedImage

// Use the same 18 x 20 coordinate system and bottom-left origin as DesktopTray.m.
internal class AwtTrayImages(size: Dimension, val dark: Boolean) {
    val idle = render(size, online = false)
    val online = render(size, online = true)

    private fun render(size: Dimension, online: Boolean): BufferedImage {
        val image = BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        try {
            val scale = minOf(size.width / 18.0, size.height / 20.0)
            g.translate((size.width - 18 * scale) / 2, (size.height + 20 * scale) / 2)
            g.scale(scale, -scale)
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            g.color = if (dark) Color.WHITE else Color.BLACK
            g.fill(Ellipse2D.Double(1.25, 0.75, 15.5, 15.5))
            val crown = Path2D.Double().apply {
                moveTo(3.1, 14.65)
                lineTo(1.55, 16.35)
                lineTo(3.35, 16.6)
                lineTo(3.4, 18.35)
                lineTo(4.95, 17.5)
                lineTo(5.85, 19.0)
                lineTo(6.95, 16.75)
                quadTo(4.85, 16.3, 3.1, 14.65)
                closePath()
            }
            g.fill(crown)
            g.fill(Ellipse2D.Double(0.95, 15.75, 1.2, 1.2))
            g.fill(Ellipse2D.Double(2.8, 17.75, 1.2, 1.2))
            g.fill(Ellipse2D.Double(5.25, 18.4, 1.2, 1.2))
            if (online) {
                g.composite = AlphaComposite.Clear
                g.stroke = BasicStroke(1.9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                val check = Path2D.Double().apply {
                    moveTo(5.4, 8.6)
                    lineTo(8.0, 6.0)
                    lineTo(12.6, 11.0)
                }
                g.draw(check)
            }
        } finally {
            g.dispose()
        }
        return image
    }
}
