package com.aerotally.navdata.domain.entity;

import java.time.OffsetDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("navdata_cycle")
public class NavdataCycleEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String airacCode;
    private OffsetDateTime effectiveFrom;
    private OffsetDateTime effectiveTo;
    private String status;
    private OffsetDateTime publishedAt;
    private Integer airportCount;
    private Integer airwayCount;
    private Integer waypointCount;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getAiracCode() { return airacCode; }
    public void setAiracCode(String airacCode) { this.airacCode = airacCode; }
    public OffsetDateTime getEffectiveFrom() { return effectiveFrom; }
    public void setEffectiveFrom(OffsetDateTime effectiveFrom) { this.effectiveFrom = effectiveFrom; }
    public OffsetDateTime getEffectiveTo() { return effectiveTo; }
    public void setEffectiveTo(OffsetDateTime effectiveTo) { this.effectiveTo = effectiveTo; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public OffsetDateTime getPublishedAt() { return publishedAt; }
    public void setPublishedAt(OffsetDateTime publishedAt) { this.publishedAt = publishedAt; }
    public Integer getAirportCount() { return airportCount; }
    public void setAirportCount(Integer airportCount) { this.airportCount = airportCount; }
    public Integer getAirwayCount() { return airwayCount; }
    public void setAirwayCount(Integer airwayCount) { this.airwayCount = airwayCount; }
    public Integer getWaypointCount() { return waypointCount; }
    public void setWaypointCount(Integer waypointCount) { this.waypointCount = waypointCount; }
}
