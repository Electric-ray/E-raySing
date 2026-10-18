package com.example.eraysing.data

import android.net.Uri
import android.provider.DocumentsContract

/**
 * 시스템 폴더 선택기(ACTION_OPEN_DOCUMENT_TREE)가 돌려주는 주소를 파일 경로로 바꾼다.
 * 이 앱은 전체 파일 접근 권한으로 경로 기반 스캔/재생을 하므로 경로가 필요하다.
 * 내부 저장소와 SD 카드(외부 저장소 제공자)의 폴더만 변환할 수 있다.
 */
object FolderPaths {

    private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

    /** 변환할 수 없는 위치(다운로드 제공자, 클라우드 등)면 null */
    fun treeUriToPath(uri: Uri, primaryRoot: String): String? {
        if (uri.authority != EXTERNAL_STORAGE_AUTHORITY) return null
        val id = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
        return docIdToPath(id, primaryRoot)
    }

    /**
     * 문서 ID → 경로.
     *  "primary:Music/midi"        → "<primaryRoot>/Music/midi"
     *  "1A2B-3C4D:노래/midi"        → "/storage/1A2B-3C4D/노래/midi"  (SD 카드)
     *  "primary:"                  → "<primaryRoot>"
     */
    fun docIdToPath(docId: String, primaryRoot: String): String? {
        val idx = docId.indexOf(':')
        if (idx <= 0) return null
        val volume = docId.substring(0, idx)
        val rel = docId.substring(idx + 1).trim('/')
        val base = if (volume.equals("primary", ignoreCase = true)) primaryRoot.trimEnd('/') else "/storage/$volume"
        return if (rel.isEmpty()) base else "$base/$rel"
    }
}