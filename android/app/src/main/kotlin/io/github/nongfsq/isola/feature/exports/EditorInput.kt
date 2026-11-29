package io.github.nongfsq.isola.feature.exports

import io.github.nongfsq.isola.core.rules.ExportEditor
import io.github.nongfsq.isola.core.rules.RuleFile

/** What S6 edits for: the file, the rule and its label, its private roots, and where folders come from. */
data class EditorInput(
    val file: RuleFile,
    val name: String,
    val label: String,
    /** [ExportEditor.privateRoots]: the first that exists is listed for *From*. */
    val roots: List<String>,
    val folders: FolderSource,
)
