package com.spotify.clone.core.model

/** "1 song" / "N songs". */
fun songCount(n: Int): String = "$n ${if (n == 1) "song" else "songs"}"
