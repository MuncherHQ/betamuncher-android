package com.betamuncher.app.data.model

/**
 * Home's list order. Labels live in string resources on the UI side, not here, so the model stays
 * free of display text. Persisted by [name]: renaming a constant resets the user's saved choice.
 */
enum class SortOption {
    STATUS,
    NAME_ASC,
    NAME_DESC,
    RECENTLY_CHECKED,
}
