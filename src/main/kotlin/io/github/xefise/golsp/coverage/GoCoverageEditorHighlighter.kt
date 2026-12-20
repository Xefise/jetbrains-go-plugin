package io.github.xefise.golsp.coverage

import com.intellij.coverage.CoverageDataManager
import com.intellij.coverage.CoverageSuitesBundle
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.colors.CodeInsightColors
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.editor.markup.HighlighterLayer
import com.intellij.openapi.editor.markup.LineMarkerRendererEx
import com.intellij.openapi.editor.markup.RangeHighlighter
import com.intellij.openapi.editor.markup.TextAttributes
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.rt.coverage.data.LineCoverage
import com.intellij.rt.coverage.data.LineData
import com.intellij.rt.coverage.data.ProjectData
import com.intellij.util.ui.JBUI
import io.github.xefise.golsp.coverage.model.GoLineStatus
import java.awt.Font
import java.awt.Graphics
import java.awt.Rectangle
import java.util.concurrent.atomic.AtomicInteger

/** Line coverage of the current Go suite in open editors: a gutter bar, plus the line background if the scheme defines one. */
@Service(Service.Level.PROJECT)
class GoCoverageEditorHighlighter(private val project: Project) : Disposable {
    private class Shown(val data: ProjectData, val timestamp: Long)

    // EDT-only state.
    private var shown: Shown? = null
    private val highlighters = ArrayList<RangeHighlighter>()

    // Bumped on every suite change so that a late show() of a replaced or closed suite is dropped.
    private val generation = AtomicInteger()

    init {
        project.messageBus.connect(this).subscribe(
            FileEditorManagerListener.FILE_EDITOR_MANAGER,
            object : FileEditorManagerListener {
                override fun fileOpened(source: FileEditorManager, file: VirtualFile) {
                    val current = shown ?: return
                    source.getAllEditors(file).filterIsInstance<TextEditor>().forEach { highlight(it.editor, current) }
                }
            },
        )
    }

    /** Called from any thread when the suite is chosen, replaced or closed. */
    fun suiteChanged() {
        generation.incrementAndGet()
        ApplicationManager.getApplication().invokeLater { if (!project.isDisposed) clear() }
    }

    /** Called from any thread once [bundle]'s data is loaded. */
    fun suiteLoaded(bundle: CoverageSuitesBundle) {
        val data = bundle.coverageData ?: return
        val expected = generation.get()
        ApplicationManager.getApplication().invokeLater {
            if (!project.isDisposed && generation.get() == expected && bundle in CoverageDataManager.getInstance(project).activeSuites()) {
                show(data, bundle.lastCoverageTimeStamp)
            }
        }
    }

    internal fun show(data: ProjectData, timestamp: Long) {
        ApplicationManager.getApplication().assertIsDispatchThread()
        clear()
        val current = Shown(data, timestamp)
        shown = current
        FileEditorManager.getInstance(project).allEditors.filterIsInstance<TextEditor>().forEach { highlight(it.editor, current) }
    }

    internal fun clear() {
        ApplicationManager.getApplication().assertIsDispatchThread()
        shown = null
        highlighters.forEach { if (it.isValid) it.dispose() }
        highlighters.clear()
    }

    internal fun highlighters(): List<RangeHighlighter> = highlighters.filter { it.isValid }

    private fun highlight(editor: Editor, current: Shown) {
        // Highlighters of closed editors are invalid; drop them so reopening files does not grow the list.
        highlighters.removeAll { !it.isValid }
        val document = editor.document
        val file = FileDocumentManager.getInstance().getFile(document) ?: return
        if (!file.name.endsWith(".go") || file.name.endsWith("_test.go")) return
        // Lines of an edited file no longer match the profile.
        if (file.timeStamp > current.timestamp || FileDocumentManager.getInstance().isFileModified(file)) return
        val lines = current.data.getClassData(GoCoverageEngine.pathKey(file.path))?.lines ?: return
        val markup = editor.markupModel
        for (line in lines.filterIsInstance<LineData>()) {
            // Profile lines are 1-based.
            val index = line.lineNumber - 1
            if (index < 0 || index >= document.lineCount) continue
            val key = keyOf(GoLineStatus.of(line.hits, line.status == LineCoverage.PARTIAL.toInt()))
            // Only the background: the keys' foreground is the gutter color and must not recolor the code.
            val background = editor.colorsScheme.getAttributes(key).backgroundColor?.let { TextAttributes(null, it, null, null, Font.PLAIN) }
            markup.addLineHighlighter(index, HighlighterLayer.ADDITIONAL_SYNTAX - 1, background).apply {
                lineMarkerRenderer = Marker(key)
                highlighters += this
            }
        }
    }

    override fun dispose() {
        highlighters.clear()
        shown = null
    }

    internal class Marker(val key: TextAttributesKey) : LineMarkerRendererEx {
        override fun paint(editor: Editor, g: Graphics, r: Rectangle) {
            val attributes = editor.colorsScheme.getAttributes(key)
            g.color = attributes.backgroundColor ?: attributes.foregroundColor ?: return
            g.fillRect(r.x, r.y, r.width.coerceAtMost(JBUI.scale(WIDTH)), r.height)
        }

        override fun getPosition(): LineMarkerRendererEx.Position = LineMarkerRendererEx.Position.LEFT
    }

    companion object {
        private const val WIDTH = 8

        fun getInstance(project: Project): GoCoverageEditorHighlighter = project.service()

        internal fun keyOf(status: GoLineStatus): TextAttributesKey = when (status) {
            GoLineStatus.FULL -> CodeInsightColors.LINE_FULL_COVERAGE
            GoLineStatus.PARTIAL -> CodeInsightColors.LINE_PARTIAL_COVERAGE
            GoLineStatus.NONE -> CodeInsightColors.LINE_NONE_COVERAGE
        }
    }
}
