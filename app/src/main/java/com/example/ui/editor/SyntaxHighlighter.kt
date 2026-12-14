package com.example.ui.editor

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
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

class SyntaxHighlightVisualTransformation(
  private val language: FileLanguage,
) : VisualTransformation {

  override fun filter(text: AnnotatedString): TransformedText {
    val highlighted = highlight(text.text, language)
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

    private val gradleKeywords =
      setOf(
        "plugins", "id", "android", "defaultConfig", "buildTypes", "release", "debug",
        "compileOptions", "dependencies", "implementation", "testImplementation",
        "pluginManagement", "dependencyResolutionManagement", "repositories", "include",
        "namespace", "compileSdk", "minSdk", "targetSdk", "applicationId", "versionCode",
        "versionName", "minifyEnabled", "true", "false",
      )

    fun highlight(source: String, language: FileLanguage): AnnotatedString {
      val builder = AnnotatedString.Builder(source)
      builder.addStyle(SpanStyle(color = TextPrimary), 0, source.length)

      when (language) {
        FileLanguage.JAVA -> highlightJavaLike(source, builder, javaKeywords)
        FileLanguage.GRADLE -> highlightJavaLike(source, builder, gradleKeywords)
        FileLanguage.XML -> highlightXml(source, builder)
        else -> {
          Regex("""(#.*$)""", RegexOption.MULTILINE).findAll(source).forEach {
            builder.addStyle(SpanStyle(color = SyntaxComment), it.range.first, it.range.last + 1)
          }
        }
      }
      return builder.toAnnotatedString()
    }

    private fun highlightJavaLike(
      source: String,
      builder: AnnotatedString.Builder,
      keywords: Set<String>,
    ) {
      // Numbers
      Regex("""\b\d+(\.\d+)?[fFlL]?\b""").findAll(source).forEach {
        builder.addStyle(SpanStyle(color = SyntaxNumber), it.range.first, it.range.last + 1)
      }
      // PascalCase types
      Regex("""\b[A-Z][A-Za-z0-9_]*\b""").findAll(source).forEach {
        builder.addStyle(SpanStyle(color = SyntaxType), it.range.first, it.range.last + 1)
      }
      // Keywords
      Regex("""\b[a-z_][a-zA-Z0-9_]*\b""").findAll(source).forEach {
        if (it.value in keywords) {
          builder.addStyle(
            SpanStyle(color = SyntaxKeyword, fontWeight = FontWeight.SemiBold),
            it.range.first,
            it.range.last + 1,
          )
        }
      }
      // Annotations
      Regex("""@[A-Za-z_][A-Za-z0-9_]*""").findAll(source).forEach {
        builder.addStyle(SpanStyle(color = SyntaxAnnotation), it.range.first, it.range.last + 1)
      }
      // Strings & chars (applied after keywords so strings override inside quotes)
      Regex(""""([^"\\]|\\.)*"|'([^'\\]|\\.)*'""").findAll(source).forEach {
        builder.addStyle(SpanStyle(color = SyntaxString), it.range.first, it.range.last + 1)
      }
      // Comments (applied last so comments override everything inside them)
      Regex("""//.*$|/\*[\s\S]*?\*/""", RegexOption.MULTILINE).findAll(source).forEach {
        builder.addStyle(SpanStyle(color = SyntaxComment), it.range.first, it.range.last + 1)
      }
    }

    private fun highlightXml(source: String, builder: AnnotatedString.Builder) {
      // Tag names
      Regex("""</?[A-Za-z0-9_.:-]+|/?>""").findAll(source).forEach {
        builder.addStyle(
          SpanStyle(color = SyntaxTag, fontWeight = FontWeight.SemiBold),
          it.range.first,
          it.range.last + 1,
        )
      }
      // Attributes
      Regex("""\b[A-Za-z0-9_.:-]+(?=\s*=)""").findAll(source).forEach {
        builder.addStyle(SpanStyle(color = SyntaxAttr), it.range.first, it.range.last + 1)
      }
      // Strings
      Regex(""""[^"]*"""").findAll(source).forEach {
        builder.addStyle(SpanStyle(color = SyntaxString), it.range.first, it.range.last + 1)
      }
      // XML comments
      Regex("""<!--[\s\S]*?-->""").findAll(source).forEach {
        builder.addStyle(SpanStyle(color = SyntaxComment), it.range.first, it.range.last + 1)
      }
    }
  }
}
