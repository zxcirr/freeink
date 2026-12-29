package com.freeink.app.editor

// Mark on enqueue. Even a completely empty panel needs at most one slot per pixel.
internal fun floodFill(source: IntArray, ink: IntArray, width: Int, start: Int, color: Int) {
    val target = source[start]
    if (target == color) return
    val queue = IntArray(source.size)
    var head = 0
    var tail = 0
    fun visit(i: Int) {
        if (source[i] == target) {
            source[i] = color
            ink[i] = color
            queue[tail++] = i
        }
    }
    visit(start)
    while (head < tail) {
        val i = queue[head++]
        if (i % width > 0) visit(i - 1)
        if (i % width < width - 1) visit(i + 1)
        if (i >= width) visit(i - width)
        if (i + width < source.size) visit(i + width)
    }
}
