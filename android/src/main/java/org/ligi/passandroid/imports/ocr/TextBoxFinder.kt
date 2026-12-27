package org.ligi.passandroid.imports.ocr

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot

/** Finds the text boxes in the map of a text detection model. Each value of the map is the probability of text. */
internal class TextBoxFinder(private val map: FloatArray, private val width: Int, private val height: Int) {

    private class Point(val x: Float, val y: Float)

    private val visited = BooleanArray(map.size)

    fun boxes(): List<TextBox> = map.indices.asSequence()
        .filter { isNewText(it) }
        .mapNotNull { start -> smallestBox(hull(outline(start))) }
        .filter { minOf(it.width, it.height) >= MIN_SIDE && probability(it) >= MIN_PROBABILITY }
        // The model marks only the core of a line.
        .map { it.grown(it.width * it.height * GROWTH / (2 * (it.width + it.height))) }
        .take(MAX_BOXES)
        .toList()

    private fun isNewText(index: Int) = !visited[index] && map[index] > TEXT_THRESHOLD

    /** The first and last point of each row of the text area around [start]. */
    private fun outline(start: Int): List<Point> {
        val firsts = HashMap<Int, Int>()
        val lasts = HashMap<Int, Int>()
        val pending = ArrayDeque(listOf(start))
        visited[start] = true
        while (pending.isNotEmpty()) {
            val index = pending.removeLast()
            val x = index % width
            val y = index / width
            firsts[y] = minOf(firsts[y] ?: x, x)
            lasts[y] = maxOf(lasts[y] ?: x, x)
            neighbors(x, y).filter(::isNewText).forEach {
                visited[it] = true
                pending += it
            }
        }
        return firsts.map { (y, x) -> Point(x.toFloat(), y.toFloat()) } + lasts.map { (y, x) -> Point(x.toFloat(), y.toFloat()) }
    }

    private fun neighbors(x: Int, y: Int): List<Int> = buildList(8) {
        for (row in maxOf(y - 1, 0)..minOf(y + 1, height - 1)) {
            for (column in maxOf(x - 1, 0)..minOf(x + 1, width - 1)) {
                add(row * width + column)
            }
        }
    }

    private fun hull(points: List<Point>): List<Point> {
        val sorted = points.sortedWith(compareBy(Point::x, Point::y))
        return halfHull(sorted) + halfHull(sorted.asReversed())
    }

    private fun halfHull(points: List<Point>): List<Point> {
        val kept = ArrayList<Point>()
        for (point in points) {
            while (kept.size > 1 && turn(kept[kept.size - 2], kept.last(), point) <= 0) kept.removeAt(kept.size - 1)
            kept += point
        }
        return kept.dropLast(1)
    }

    private fun turn(a: Point, b: Point, c: Point) = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)

    /** The smallest rectangle around the hull has one side on an edge of the hull. */
    private fun smallestBox(hull: List<Point>): TextBox? = hull.indices
        .mapNotNull { index -> boxAlong(hull[index], hull[(index + 1) % hull.size], hull) }
        .minByOrNull { it.width * it.height }

    private fun boxAlong(from: Point, to: Point, hull: List<Point>): TextBox? {
        val length = hypot(to.x - from.x, to.y - from.y)
        if (length == 0f) return null
        var x = (to.x - from.x) / length
        var y = (to.y - from.y) / length
        // Turn by quarters until the direction points to the right: text is more or less level.
        while (x < -y || x <= y) {
            x = -y.also { y = x }
        }
        val along = hull.map { it.x * x + it.y * y }
        val down = hull.map { it.y * x - it.x * y }
        val left = along.min()
        val top = down.min()
        return TextBox(left * x - top * y, left * y + top * x, x, y, along.max() - left, down.max() - top)
    }

    private fun probability(box: TextBox): Float {
        val spanX = (box.width * box.directionX + box.height * abs(box.directionY)) / 2
        val spanY = (box.width * abs(box.directionY) + box.height * box.directionX) / 2
        var sum = 0f
        var count = 0
        for (y in rangeAround(box.centerY, spanY, height)) {
            for (x in rangeAround(box.centerX, spanX, width)) {
                val along = (x - box.left) * box.directionX + (y - box.top) * box.directionY
                val down = (y - box.top) * box.directionX - (x - box.left) * box.directionY
                if (along in 0f..box.width && down in 0f..box.height) {
                    sum += map[y * width + x]
                    count++
                }
            }
        }
        return if (count == 0) 0f else sum / count
    }

    private fun rangeAround(center: Float, span: Float, size: Int): IntRange =
        maxOf(floor(center - span).toInt(), 0)..minOf(ceil(center + span).toInt(), size - 1)

    // The values come from the configuration that PaddleOCR publishes with the model.
    private companion object {
        const val TEXT_THRESHOLD = 0.2f
        const val MIN_PROBABILITY = 0.45f
        const val GROWTH = 1.4f
        const val MIN_SIDE = 3f
        const val MAX_BOXES = 400
    }
}
