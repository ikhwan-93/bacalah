package app.bacalah.core.model

enum class ReadingDirection {
    RIGHT_TO_LEFT,
    LEFT_TO_RIGHT,
    VERTICAL,
}

enum class ReadingStatus {
    READING,
    COMPLETED,
    ON_HOLD,
    PLAN_TO_READ,
    DROPPED,
}
