package com.example.ui.editor

data class FoldableRegion(
  val startLine: Int,
  val endLine: Int,
  val headerPreview: String,
)

data class BracketMatchInfo(
  val openIndex: Int,
  val closeIndex: Int,
  val openLine: Int,
  val closeLine: Int,
  val symbolPair: String,
)

object CodeEditorHelpers {

  fun countLines(source: String): Int {
    var count = 1
    for (i in 0 until source.length) {
      if (source[i] == '\n') count++
    }
    return count
  }

  fun lineNumberAt(source: String, cursorIndex: Int): Int {
    val safeEnd = cursorIndex.coerceIn(0, source.length)
    var line = 1
    for (i in 0 until safeEnd) {
      if (source[i] == '\n') line++
    }
    return line
  }

  fun offsetForLine(source: String, oneBasedLine: Int): Int {
    if (oneBasedLine <= 1) return 0
    var line = 1
    for (i in 0 until source.length) {
      if (source[i] == '\n') {
        line++
        if (line >= oneBasedLine) return (i + 1).coerceAtMost(source.length)
      }
    }
    return source.length
  }

  /**
   * Detects collapsible brace/tag blocks so users can fold or inspect long files cleanly.
   */
  fun findFoldableRegions(source: String, maxRegions: Int = 80): List<FoldableRegion> {
    val regions = mutableListOf<FoldableRegion>()
    val stack = ArrayDeque<Pair<Int, String>>()
    var idx = 0
    for (line in source.lineSequence()) {
      val trimmed = line.trim()
      val opens = trimmed.count { it == '{' }
      val closes = trimmed.count { it == '}' }
      repeat(opens) {
        stack.addLast((idx + 1) to trimmed.take(48))
      }
      repeat(closes) {
        if (stack.isNotEmpty()) {
          val (startLine, header) = stack.removeLast()
          val endLine = idx + 1
          if (endLine - startLine >= 2) {
            regions.add(FoldableRegion(startLine, endLine, header))
            if (regions.size >= maxRegions) return regions.sortedBy { it.startLine }
          }
        }
      }
      idx++
    }
    return regions.sortedBy { it.startLine }
  }

  /**
   * Computes matching bracket near the cursor offset for real-time bracket matching indicator
   * without scanning arbitrarily huge files on the UI thread.
   */
  fun findMatchingBracket(
    source: String,
    cursorIndex: Int,
    maxScanDistance: Int = 6_000,
  ): BracketMatchInfo? {
    if (source.isEmpty()) return null
    val idx =
      when {
        cursorIndex in source.indices && source[cursorIndex] in "(){}[]" -> cursorIndex
        cursorIndex - 1 in source.indices && source[cursorIndex - 1] in "(){}[]" -> cursorIndex - 1
        else -> return null
      }
    val ch = source[idx]
    val (target, forward) =
      when (ch) {
        '{' -> '}' to true
        '(' -> ')' to true
        '[' -> ']' to true
        '}' -> '{' to false
        ')' -> '(' to false
        ']' -> '[' to false
        else -> return null
      }
    var depth = 0
    var pos = idx
    var steps = 0
    while (pos in source.indices && steps <= maxScanDistance) {
      val cur = source[pos]
      if (cur == ch) depth++
      else if (cur == target) {
        depth--
        if (depth == 0) {
          val openIdx = minOf(idx, pos)
          val closeIdx = maxOf(idx, pos)
          val openLine =
            if (source.length <= 40_000) lineNumberAt(source, openIdx)
            else 1
          val closeLine =
            if (source.length <= 40_000) {
              var delta = 0
              for (k in openIdx until closeIdx) {
                if (source[k] == '\n') delta++
              }
              openLine + delta
            } else {
              1
            }
          return BracketMatchInfo(
            openIndex = openIdx,
            closeIndex = closeIdx,
            openLine = openLine,
            closeLine = closeLine,
            symbolPair = "${source[openIdx]}${source[closeIdx]}",
          )
        }
      }
      pos = if (forward) pos + 1 else pos - 1
      steps++
    }
    return null
  }
}
