package com.example.ui.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.example.data.prefs.SyntaxThemePreset
import com.example.project.FileLanguage
import com.example.ui.theme.SyntaxAnnotation
import com.example.ui.theme.SyntaxAttr
import com.example.ui.theme.SyntaxComment
import com.example.ui.theme.SyntaxKeyword
import com.example.ui.theme.SyntaxNumber
import com.example.ui.theme.SyntaxString
import com.example.ui.theme.SyntaxTag
import com.example.ui.theme.SyntaxType
import com.example.ui.theme.TextPrimary

data class SyntaxPalette(
  val text: Color = TextPrimary,
  val keyword: Color = SyntaxKeyword,
  val type: Color = SyntaxType,
  val string: Color = SyntaxString,
  val comment: Color = SyntaxComment,
  val annotation: Color = SyntaxAnnotation,
  val number: Color = SyntaxNumber,
  val tag: Color = SyntaxTag,
  val attr: Color = SyntaxAttr,
) {
  companion object {
    fun forPreset(preset: SyntaxThemePreset, isLightSurface: Boolean = false): SyntaxPalette =
      if (isLightSurface) {
        SyntaxPalette(
          text = Color(0xFF101828),
          keyword = Color(0xFF0055CC),
          type = Color(0xFF007A55),
          string = Color(0xFFB45309),
          comment = Color(0xFF667085),
          annotation = Color(0xFF0284C7),
          number = Color(0xFF7C3AED),
          tag = Color(0xFF0284C7),
          attr = Color(0xFF007A55),
        )
      } else {
        when (preset) {
          SyntaxThemePreset.NEBULA_CYBER -> SyntaxPalette()
          SyntaxThemePreset.DRACULA_PRO ->
            SyntaxPalette(
              text = Color(0xFFF8F8F2),
              keyword = Color(0xFFFF79C6),
              type = Color(0xFF8BE9FD),
              string = Color(0xFFF1FA8C),
              comment = Color(0xFF6272A4),
              annotation = Color(0xFF50FA7B),
              number = Color(0xFFBD93F9),
              tag = Color(0xFFFF79C6),
              attr = Color(0xFF50FA7B),
            )
          SyntaxThemePreset.HIGH_CONTRAST ->
            SyntaxPalette(
              text = Color(0xFFFFFFFF),
              keyword = Color(0xFF66D9FF),
              type = Color(0xFF39FF14),
              string = Color(0xFFFFE066),
              comment = Color(0xFF8B9EC2),
              annotation = Color(0xFF00FFFF),
              number = Color(0xFFFF9EFF),
              tag = Color(0xFF66D9FF),
              attr = Color(0xFF39FF14),
            )
        }
      }
  }
}

class SyntaxHighlightVisualTransformation(
  private val language: FileLanguage,
  private val palette: SyntaxPalette = SyntaxPalette(),
) : VisualTransformation {

  override fun filter(text: AnnotatedString): TransformedText {
    // Guard against sluggish styling on giant files (>65k chars): highlight safely within cap
    val highlighted =
      if (text.text.length > 65_000) {
        AnnotatedString(text.text)
      } else {
        highlight(text.text, language, palette)
      }
    return TransformedText(highlighted, OffsetMapping.Identity)
  }

  companion object {
    private val javaKeywords =
      setOf(
        "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class",
        "const", "continue", "default", "do", "double", "else", "enum", "extends", "final",
        "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int",
        "interface", "long", "native", "new", "package", "private", "protected", "public",
        "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
        "throw", "throws", "transient", "try", "void", "volatile", "while", "true", "false",
        "null",
      )

    private val kotlinKeywords =
      javaKeywords +
        setOf(
          "val", "var", "fun", "object", "companion", "data", "sealed", "override", "open",
          "internal", "suspend", "inline", "reified", "when", "is", "as", "in", "out", "by",
          "init", "constructor", "lateinit", "typealias", "vararg", "tailrec", "operator",
        )

    private val gradleKeywords =
      setOf(
        "plugins", "id", "android", "defaultConfig", "buildTypes", "release", "debug",
        "compileOptions", "kotlinOptions", "dependencies", "implementation", "testImplementation",
        "pluginManagement", "dependencyResolutionManagement", "repositories", "include",
        "namespace", "compileSdk", "minSdk", "targetSdk", "applicationId", "versionCode",
        "versionName", "minifyEnabled", "proguardFiles", "true", "false", "val",
      )

    fun highlight(
      source: String,
      language: FileLanguage,
      palette: SyntaxPalette = SyntaxPalette(),
    ): AnnotatedString {
      val builder = AnnotatedString.Builder(source)
      builder.addStyle(SpanStyle(color = palette.text), 0, source.length)

      when (language) {
        FileLanguage.JAVA -> highlightCodeLike(source, builder, javaKeywords, palette)
        FileLanguage.KOTLIN -> highlightCodeLike(source, builder, kotlinKeywords, palette)
        FileLanguage.GRADLE -> highlightCodeLike(source, builder, gradleKeywords, palette)
        FileLanguage.XML -> highlightXml(source, builder, palette)
        FileLanguage.JSON -> highlightJson(source, builder, palette)
        else -> {
          Regex("""(#.*$)""", RegexOption.MULTILINE).findAll(source).forEach {
            builder.addStyle(SpanStyle(color = palette.comment), it.range.first, it.range.last + 1)
          }
        }
      }
      return builder.toAnnotatedString()
    }

    private fun highlightCodeLike(
      source: String,
      builder: AnnotatedString.Builder,
      keywords: Set<String>,
      palette: SyntaxPalette,
    ) {
      Regex("""\b\d+(\.\d+)?[fFlL]?\b""").findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.number), it.range.first, it.range.last + 1)
      }
      Regex("""\b[A-Z][A-Za-z0-9_]*\b""").findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.type), it.range.first, it.range.last + 1)
      }
      Regex("""\b[a-z_][a-zA-Z0-9_]*\b""").findAll(source).forEach {
        if (it.value in keywords) {
          builder.addStyle(
            SpanStyle(color = palette.keyword, fontWeight = FontWeight.SemiBold),
            it.range.first,
            it.range.last + 1,
          )
        }
      }
      Regex("""@[A-Za-z_][A-Za-z0-9_]*""").findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.annotation), it.range.first, it.range.last + 1)
      }
      Regex(""""([^"\\]|\\.)*"|'([^'\\]|\\.)*'""").findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.string), it.range.first, it.range.last + 1)
      }
      Regex("""//.*$|/\*[\s\S]*?\*/""", RegexOption.MULTILINE).findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.comment), it.range.first, it.range.last + 1)
      }
    }

    private fun highlightXml(
      source: String,
      builder: AnnotatedString.Builder,
      palette: SyntaxPalette,
    ) {
      Regex("""</?[A-Za-z0-9_.:-]+|/?>""").findAll(source).forEach {
        builder.addStyle(
          SpanStyle(color = palette.tag, fontWeight = FontWeight.SemiBold),
          it.range.first,
          it.range.last + 1,
        )
      }
      Regex("""\b[A-Za-z0-9_.:-]+(?=\s*=)""").findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.attr), it.range.first, it.range.last + 1)
      }
      Regex(""""[^"]*"""").findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.string), it.range.first, it.range.last + 1)
      }
      Regex("""<!--[\s\S]*?-->""").findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.comment), it.range.first, it.range.last + 1)
      }
    }

    private fun highlightJson(
      source: String,
      builder: AnnotatedString.Builder,
      palette: SyntaxPalette,
    ) {
      Regex("""\b(true|false|null)\b""").findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.keyword), it.range.first, it.range.last + 1)
      }
      Regex("""\b-?\d+(\.\d+)?\b""").findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.number), it.range.first, it.range.last + 1)
      }
      Regex(""""([^"\\]|\\.)*"""").findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.string), it.range.first, it.range.last + 1)
      }
    }
  }
}
