package com.aerotally.navdata.domain.entity;

import java.math.BigDecimal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("runway")
public class RunwayEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long airportId;
    private String designator;
    private Integer lengthM;
    private BigDecimal headingDeg;
    private String surface;
    private Boolean ils;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getAirportId() { return airportId; }
    public void setAirportId(Long airportId) { this.airportId = airportId; }
    public String getDesignator() { return designator; }
    public void setDesignator(String designator) { this.designator = designator; }
    public Integer getLengthM() { return lengthM; }
    public void setLengthM(Integer lengthM) { this.lengthM = lengthM; }
    public BigDecimal getHeadingDeg() { return headingDeg; }
    public void setHeadingDeg(BigDecimal headingDeg) { this.headingDeg = headingDeg; }
    public String getSurface() { return surface; }
    public void setSurface(String surface) { this.surface = surface; }
    public Boolean getIls() { return ils; }
    public void setIls(Boolean ils) { this.ils = ils; }
}
