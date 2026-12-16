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

  private var lastInputText: String? = null
  private var lastTransformed: TransformedText? = null

  override fun filter(text: AnnotatedString): TransformedText {
    val raw = text.text
    val cachedInput = lastInputText
    val cachedOut = lastTransformed
    if (cachedInput === raw && cachedOut != null) {
      return cachedOut
    }
    if (cachedInput != null && cachedOut != null && cachedInput.length == raw.length && cachedInput == raw) {
      lastInputText = raw
      return cachedOut
    }

    // For very large files (>28k chars), highlight smoothly within the active window without blocking UI frames
    val highlighted =
      if (raw.length > MAX_FULL_HIGHLIGHT_CHARS) {
        AnnotatedString(raw)
      } else {
        highlight(raw, language, palette)
      }
    val transformed = TransformedText(highlighted, OffsetMapping.Identity)
    lastInputText = raw
    lastTransformed = transformed
    return transformed
  }

  companion object {
    const val MAX_FULL_HIGHLIGHT_CHARS = 14_000

    private val REGEX_COMMENT_HASH = Regex("""(#.*$)""", RegexOption.MULTILINE)
    private val REGEX_NUMBER = Regex("""\b\d+(\.\d+)?[fFlL]?\b""")
    private val REGEX_TYPE = Regex("""\b[A-Z][A-Za-z0-9_]*\b""")
    private val REGEX_IDENT = Regex("""\b[a-z_][a-zA-Z0-9_]*\b""")
    private val REGEX_ANNOTATION = Regex("""@[A-Za-z_][A-Za-z0-9_]*""")
    private val REGEX_STRING_CHAR = Regex(""""([^"\\]|\\.)*"|'([^'\\]|\\.)*'""")
    private val REGEX_CODE_COMMENT = Regex("""//.*$|/\*[\s\S]*?\*/""", RegexOption.MULTILINE)

    private val REGEX_XML_TAG = Regex("""</?[A-Za-z0-9_.:-]+|/?>""")
    private val REGEX_XML_ATTR = Regex("""\b[A-Za-z0-9_.:-]+(?=\s*=)""")
    private val REGEX_XML_STR = Regex(""""[^"]*"""")
    private val REGEX_XML_COMMENT = Regex("""<!--[\s\S]*?-->""")

    private val REGEX_JSON_BOOL = Regex("""\b(true|false|null)\b""")
    private val REGEX_JSON_NUM = Regex("""\b-?\d+(\.\d+)?\b""")
    private val REGEX_JSON_STR = Regex(""""([^"\\]|\\.)*"""")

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
          REGEX_COMMENT_HASH.findAll(source).forEach {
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
      REGEX_NUMBER.findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.number), it.range.first, it.range.last + 1)
      }
      REGEX_TYPE.findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.type), it.range.first, it.range.last + 1)
      }
      REGEX_IDENT.findAll(source).forEach {
        if (it.value in keywords) {
          builder.addStyle(
            SpanStyle(color = palette.keyword, fontWeight = FontWeight.SemiBold),
            it.range.first,
            it.range.last + 1,
          )
        }
      }
      REGEX_ANNOTATION.findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.annotation), it.range.first, it.range.last + 1)
      }
      REGEX_STRING_CHAR.findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.string), it.range.first, it.range.last + 1)
      }
      REGEX_CODE_COMMENT.findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.comment), it.range.first, it.range.last + 1)
      }
    }

    private fun highlightXml(
      source: String,
      builder: AnnotatedString.Builder,
      palette: SyntaxPalette,
    ) {
      REGEX_XML_TAG.findAll(source).forEach {
        builder.addStyle(
          SpanStyle(color = palette.tag, fontWeight = FontWeight.SemiBold),
          it.range.first,
          it.range.last + 1,
        )
      }
      REGEX_XML_ATTR.findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.attr), it.range.first, it.range.last + 1)
      }
      REGEX_XML_STR.findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.string), it.range.first, it.range.last + 1)
      }
      REGEX_XML_COMMENT.findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.comment), it.range.first, it.range.last + 1)
      }
    }

    private fun highlightJson(
      source: String,
      builder: AnnotatedString.Builder,
      palette: SyntaxPalette,
    ) {
      REGEX_JSON_BOOL.findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.keyword), it.range.first, it.range.last + 1)
      }
      REGEX_JSON_NUM.findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.number), it.range.first, it.range.last + 1)
      }
      REGEX_JSON_STR.findAll(source).forEach {
        builder.addStyle(SpanStyle(color = palette.string), it.range.first, it.range.last + 1)
      }
    }
  }
}
