package com.aerotally.navdata.domain.entity;

import java.math.BigDecimal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("waypoint")
public class WaypointEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String ident;
    private BigDecimal lat;
    private BigDecimal lon;
    private String type;
    private String region;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getIdent() { return ident; }
    public void setIdent(String ident) { this.ident = ident; }
    public BigDecimal getLat() { return lat; }
    public void setLat(BigDecimal lat) { this.lat = lat; }
    public BigDecimal getLon() { return lon; }
    public void setLon(BigDecimal lon) { this.lon = lon; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getRegion() { return region; }
    public void setRegion(String region) { this.region = region; }
}
