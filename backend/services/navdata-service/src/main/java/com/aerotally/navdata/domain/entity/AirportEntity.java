package com.aerotally.navdata.domain.entity;

import java.math.BigDecimal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("airport")
public class AirportEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String icao;
    private String iata;
    private String name;
    private String city;
    private String country;
    private BigDecimal lat;
    private BigDecimal lon;
    private Integer elevationFt;
    private String tz;
    private String status;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getIcao() { return icao; }
    public void setIcao(String icao) { this.icao = icao; }
    public String getIata() { return iata; }
    public void setIata(String iata) { this.iata = iata; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }
    public BigDecimal getLat() { return lat; }
    public void setLat(BigDecimal lat) { this.lat = lat; }
    public BigDecimal getLon() { return lon; }
    public void setLon(BigDecimal lon) { this.lon = lon; }
    public Integer getElevationFt() { return elevationFt; }
    public void setElevationFt(Integer elevationFt) { this.elevationFt = elevationFt; }
    public String getTz() { return tz; }
    public void setTz(String tz) { this.tz = tz; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
