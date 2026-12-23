package com.aerotally.navdata.domain.entity;

import java.math.BigDecimal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("airway_segment")
public class AirwaySegmentEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long airwayId;
    private Integer seq;
    private String fromIdent;
    private String toIdent;
    private BigDecimal distanceNm;
    private String routeType;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getAirwayId() { return airwayId; }
    public void setAirwayId(Long airwayId) { this.airwayId = airwayId; }
    public Integer getSeq() { return seq; }
    public void setSeq(Integer seq) { this.seq = seq; }
    public String getFromIdent() { return fromIdent; }
    public void setFromIdent(String fromIdent) { this.fromIdent = fromIdent; }
    public String getToIdent() { return toIdent; }
    public void setToIdent(String toIdent) { this.toIdent = toIdent; }
    public BigDecimal getDistanceNm() { return distanceNm; }
    public void setDistanceNm(BigDecimal distanceNm) { this.distanceNm = distanceNm; }
    public String getRouteType() { return routeType; }
    public void setRouteType(String routeType) { this.routeType = routeType; }
}
