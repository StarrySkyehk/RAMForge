package com.starryskyehk.ramforge.models

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class EventCategory(val rawValue: String, val label: String) {
    lifecycle("lifecycle", "Lifecycle"),
    stress("stress", "Stress"),
    warning("warning", "MemWarn"),
    pressure("pressure", "Pressure"),
    thermal("thermal", "Thermal"),
    error("error", "Error"),
    oom("oom", "OOM"),
    automation("automation", "Automation")
}

@Serializable
enum class EventSeverity(val rawValue: String) {
    info("info"),
    warning("warning"),
    critical("critical"),
    success("success")
}

@Serializable
data class TimelineEvent(
    val id: String = UUID.randomUUID().toString(),
    val timestamp: String = "",
    val elapsedSeconds: Double,
    val category: EventCategory,
    val severity: EventSeverity,
    val title: String,
    val detail: String = ""
)
