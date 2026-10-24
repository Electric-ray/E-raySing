package com.example.eraysing.ui

import com.example.eraysing.data.Song

/**
 * 가수/제목 목록처럼 만드는 데 시간이 걸리는 화면 데이터를 보관한다.
 * 탭을 오갈 때 목록을 다시 만들지 않고 즉시 보여주기 위함. 값의 첫 항목은 만들 당시의 dbVersion.
 */
internal class LibraryCache {
    @Volatile var singers: Pair<Int, List<SingerItem>>? = null
    @Volatile var titles: Pair<Int, Map<String, List<Song>>>? = null
}