package io.github.xefise.golsp.coverage

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.colors.CodeInsightColors
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.rt.coverage.data.ProjectData
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.xefise.golsp.coverage.model.GoLineHits

class GoCoverageEditorHighlighterTest : BasePlatformTestCase() {
    private val source = "package calc\n\nfunc Abs(x int) int {\n\tif x < 0 {\n\t\treturn -x\n\t}\n\treturn x\n}\n"

    private val highlighter: GoCoverageEditorHighlighter get() = GoCoverageEditorHighlighter.getInstance(project)

    override fun tearDown() {
        try {
            highlighter.clear()
        } catch (e: Throwable) {
            addSuppressedException(e)
        } finally {
            super.tearDown()
        }
    }

    private fun data(file: VirtualFile, lines: Map<Int, GoLineHits>): ProjectData = GoCoverageRunner.projectData(mapOf(file.path to lines))

    // Lines 3..7 of [source]: the func header and `if` ran, the negative branch did not.
    private val absLines = mapOf(
        3 to GoLineHits(2, false),
        4 to GoLineHits(2, true),
        5 to GoLineHits(0, false),
        7 to GoLineHits(2, false),
    )

    private fun markers(editor: Editor): Map<Int, Any> = highlighter.highlighters()
        .filter { it.document == editor.document }
        .associate { editor.document.getLineNumber(it.startOffset) to (it.lineMarkerRenderer as GoCoverageEditorHighlighter.Marker).key }

    fun testOpenEditorGetsOneMarkerPerProfiledLineWithItsStatus() {
        val file = myFixture.configureByText("calc.go", source).virtualFile
        highlighter.show(data(file, absLines), Long.MAX_VALUE)
        // Editor lines are 0-based: profile line 3 is editor line 2.
        val expected = mapOf(
            2 to CodeInsightColors.LINE_FULL_COVERAGE,
            3 to CodeInsightColors.LINE_PARTIAL_COVERAGE,
            4 to CodeInsightColors.LINE_NONE_COVERAGE,
            6 to CodeInsightColors.LINE_FULL_COVERAGE,
        )
        assertEquals(expected, markers(myFixture.editor))
    }

    fun testClearRemovesEveryMarkerFromTheEditor() {
        val file = myFixture.configureByText("calc.go", source).virtualFile
        highlighter.show(data(file, absLines), Long.MAX_VALUE)
        highlighter.clear()
        assertEmpty(myFixture.editor.markupModel.allHighlighters.filter { it.lineMarkerRenderer is GoCoverageEditorHighlighter.Marker })
    }

    fun testShowingAnotherSuiteReplacesTheMarkersOfThePreviousOne() {
        val file = myFixture.configureByText("calc.go", source).virtualFile
        highlighter.show(data(file, absLines), Long.MAX_VALUE)
        highlighter.show(data(file, mapOf(7 to GoLineHits(0, false))), Long.MAX_VALUE)
        assertEquals(mapOf(6 to CodeInsightColors.LINE_NONE_COVERAGE), markers(myFixture.editor))
    }

    fun testLinesPastTheEndOfTheDocumentAreSkipped() {
        val file = myFixture.configureByText("calc.go", source).virtualFile
        // 8 text lines plus the empty one after the final newline: editor lines 0..8, profile lines 1..9.
        highlighter.show(data(file, mapOf(9 to GoLineHits(1, false), 10 to GoLineHits(1, false))), Long.MAX_VALUE)
        assertEquals(mapOf(8 to CodeInsightColors.LINE_FULL_COVERAGE), markers(myFixture.editor))
    }

    fun testFileChangedAfterTheCoverageRunIsNotHighlighted() {
        val file = myFixture.configureByText("calc.go", source).virtualFile
        highlighter.show(data(file, absLines), file.timeStamp - 1)
        assertEmpty(markers(myFixture.editor).keys)
    }

    fun testUnsavedEditIsNotHighlighted() {
        val file = myFixture.configureByText("calc.go", source).virtualFile
        WriteCommandAction.runWriteCommandAction(project) { myFixture.editor.document.insertString(0, "// edited\n") }
        highlighter.show(data(file, absLines), Long.MAX_VALUE)
        assertEmpty(markers(myFixture.editor).keys)
    }

    fun testTestFileIsNotHighlighted() {
        val file = myFixture.configureByText("calc_test.go", source).virtualFile
        highlighter.show(data(file, absLines), Long.MAX_VALUE)
        assertEmpty(markers(myFixture.editor).keys)
    }

    fun testFileWithoutProfileDataIsNotHighlighted() {
        val other = myFixture.addFileToProject("other.go", source).virtualFile
        myFixture.configureByText("calc.go", source)
        highlighter.show(data(other, absLines), Long.MAX_VALUE)
        assertEmpty(markers(myFixture.editor).keys)
    }

    fun testEditorOpenedWhileTheSuiteIsShownGetsHighlighted() {
        val file = myFixture.addFileToProject("calc.go", source).virtualFile
        highlighter.show(data(file, absLines), Long.MAX_VALUE)
        myFixture.openFileInEditor(file)
        assertEquals(setOf(2, 3, 4, 6), markers(myFixture.editor).keys)
    }
}
