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

  /**
   * Detects collapsible brace/tag blocks so users can fold or inspect long files cleanly.
   */
  fun findFoldableRegions(source: String): List<FoldableRegion> {
    val lines = source.lines()
    val regions = mutableListOf<FoldableRegion>()
    val stack = ArrayDeque<Pair<Int, String>>()
    lines.forEachIndexed { idx, line ->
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
          }
        }
      }
    }
    return regions.sortedBy { it.startLine }
  }

  /**
   * Computes matching bracket near the cursor offset for real-time bracket matching indicator.
   */
  fun findMatchingBracket(source: String, cursorIndex: Int): BracketMatchInfo? {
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
    while (pos in source.indices) {
      val cur = source[pos]
      if (cur == ch) depth++
      else if (cur == target) {
        depth--
        if (depth == 0) {
          val openIdx = minOf(idx, pos)
          val closeIdx = maxOf(idx, pos)
          return BracketMatchInfo(
            openIndex = openIdx,
            closeIndex = closeIdx,
            openLine = source.substring(0, openIdx).count { it == '\n' } + 1,
            closeLine = source.substring(0, closeIdx).count { it == '\n' } + 1,
            symbolPair = "${source[openIdx]}${source[closeIdx]}",
          )
        }
      }
      pos = if (forward) pos + 1 else pos - 1
    }
    return null
  }
}
