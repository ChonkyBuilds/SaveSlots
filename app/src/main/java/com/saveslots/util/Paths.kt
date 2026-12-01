package com.saveslots.util

import android.net.Uri
import android.provider.DocumentsContract

/*
 * The system pickers return content:// URIs. SaveSlots has All Files Access and works with plain
 * paths, so it only needs the path a URI points at. That works for the device's storage volumes
 * (the externalstorage provider, ids like "primary:DraStic/backup"); other providers (Downloads,
 * cloud apps) have no path, so these return null.
 */

/** content://…/tree/primary%3ADraStic%2Fbackup → /storage/emulated/0/DraStic/backup */
fun treeUriToPath(uri: Uri): String? =
    runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()?.let(::documentIdToPath)

/** content://…/document/primary%3ADraStic%2Fbackup%2FGame.dsv → /storage/emulated/0/DraStic/backup/Game.dsv */
fun documentUriToPath(uri: Uri): String? =
    runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()?.let(::documentIdToPath)

private fun documentIdToPath(docId: String): String? {
    if (':' !in docId) return null
    val volume = docId.substringBefore(':')
    // Only storage volumes: "primary" or a volume id like "1A2B-3C4D".
    if (volume != "primary" && !Regex("[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}").matches(volume)) return null
    val rel = docId.substringAfter(':', "")
    val root = if (volume == "primary") "/storage/emulated/0" else "/storage/$volume"
    return if (rel.isEmpty()) root else "$root/$rel"
}
