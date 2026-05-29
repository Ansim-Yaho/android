package com.safehighway.ai.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

@Entity(
    tableName = "local_trip_reports",
    foreignKeys = [
        ForeignKey(
            entity = TripEntity::class,
            parentColumns = ["trip_id"],
            childColumns = ["trip_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class TripReportEntity(
    @PrimaryKey
    @ColumnInfo(name = "report_id")
    val reportId: String,

    @ColumnInfo(name = "trip_id", index = true)
    val tripId: String,

    @ColumnInfo(name = "avg_safety_risk_score")
    val avgSafetyRiskScore: Double,

    @ColumnInfo(name = "max_safety_risk_score")
    val maxSafetyRiskScore: Double,

    @ColumnInfo(name = "risk_candidate_count")
    val riskCandidateCount: Int = 0,

    @ColumnInfo(name = "strong_alert_candidate_count")
    val strongAlertCandidateCount: Int = 0,

    @ColumnInfo(name = "strong_alert_delivered_count")
    val strongAlertDeliveredCount: Int = 0, // 1차 MVP는 정책상 무조건 0건 고정

    @ColumnInfo(name = "soft_notice_count")
    val softNoticeCount: Int = 0,

    @ColumnInfo(name = "rest_need_score_max")
    val restNeedScoreMax: Double?,

    @ColumnInfo(name = "created_at")
    val createdAt: String
)