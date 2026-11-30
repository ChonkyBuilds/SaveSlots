package com.saveslots.data.model

data class GameInfo(
    val name: String,
    val coverArtPath: String?,   // absolute path on device, may be null
    val systemName: String?
)
