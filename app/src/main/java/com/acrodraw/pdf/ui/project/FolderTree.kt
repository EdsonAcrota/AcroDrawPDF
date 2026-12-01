package com.acrodraw.pdf.ui.project

import com.acrodraw.pdf.data.db.SpecialtyEntity

/** Nodo del árbol de carpetas. [folder] null = carpeta virtual "Sin especialidad". */
data class FolderNode(
    val folder: SpecialtyEntity?,
    val children: List<FolderNode>,
    val documents: List<DocumentSummary>,
) {
    val key: String get() = folder?.id ?: NO_SPECIALTY
    /** Planos de esta carpeta y de todas sus subcarpetas. */
    val totalDocuments: Int get() = documents.size + children.sumOf { it.totalDocuments }
}

const val NO_SPECIALTY = "none"

/** Construye el árbol. Las carpetas cuyo padre ya no existe suben al primer nivel. */
fun buildFolderTree(folders: List<SpecialtyEntity>, documents: List<DocumentSummary>): List<FolderNode> {
    val ids = folders.map { it.id }.toSet()
    val byParent = folders.groupBy { f -> f.parentId?.takeIf { it in ids && it != f.id } }
    val docsByFolder = documents.groupBy { d -> d.document.specialtyId?.takeIf { it in ids } }

    fun node(f: SpecialtyEntity, seen: Set<String>): FolderNode {
        val path = seen + f.id
        val kids = byParent[f.id].orEmpty().filter { it.id !in path } // evita ciclos
        return FolderNode(f, kids.map { node(it, path) }, docsByFolder[f.id].orEmpty())
    }

    val roots = byParent[null].orEmpty().map { node(it, emptySet()) }
    val loose = docsByFolder[null]
    return if (loose.isNullOrEmpty()) roots else roots + FolderNode(null, emptyList(), loose)
}

/** Fila visible del árbol, ya aplanado según qué carpetas están contraídas. */
sealed interface TreeRow {
    val depth: Int
    data class Folder(val node: FolderNode, override val depth: Int, val open: Boolean) : TreeRow
    data class Document(val summary: DocumentSummary, override val depth: Int) : TreeRow
    data class Empty(val folderKey: String, override val depth: Int) : TreeRow
}

fun flattenTree(roots: List<FolderNode>, collapsed: Set<String>): List<TreeRow> = buildList {
    fun visit(n: FolderNode, depth: Int) {
        val open = n.key !in collapsed
        add(TreeRow.Folder(n, depth, open))
        if (!open) return
        n.children.forEach { visit(it, depth + 1) }
        n.documents.forEach { add(TreeRow.Document(it, depth + 1)) }
        if (n.children.isEmpty() && n.documents.isEmpty()) add(TreeRow.Empty(n.key, depth + 1))
    }
    roots.forEach { visit(it, 0) }
}

/** Todas las carpetas con su profundidad, para los selectores. */
fun flattenFolders(roots: List<FolderNode>): List<Pair<SpecialtyEntity, Int>> = buildList {
    fun visit(n: FolderNode, depth: Int) {
        n.folder?.let { add(it to depth) }
        n.children.forEach { visit(it, depth + 1) }
    }
    roots.forEach { visit(it, 0) }
}

/** Ids de una carpeta y todas sus descendientes (no se puede mover una carpeta dentro de sí misma). */
fun descendantsOf(roots: List<FolderNode>, id: String): Set<String> {
    fun find(n: FolderNode): FolderNode? = if (n.folder?.id == id) n else n.children.firstNotNullOfOrNull { find(it) }
    fun collect(n: FolderNode): Set<String> = setOfNotNull(n.folder?.id) + n.children.flatMap { collect(it) }
    return roots.firstNotNullOfOrNull { find(it) }?.let { collect(it) } ?: setOf(id)
}
