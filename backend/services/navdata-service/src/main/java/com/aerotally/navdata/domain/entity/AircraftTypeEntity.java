package com.aerotally.navdata.domain.entity;

import java.math.BigDecimal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("aircraft_type")
public class AircraftTypeEntity {

    @TableId(type = IdType.INPUT)
    private String id;
    private String icaoCode;
    private String name;
    private String category;
    private BigDecimal tasKt;
    private BigDecimal fuelFlowKgH;
    private Long mtowKg;
    private Long mlwKg;
    private Long mzfwKg;
    private Long dowKg;
    private Long maxFuelKg;
    private Integer runwayLenM;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getIcaoCode() { return icaoCode; }
    public void setIcaoCode(String icaoCode) { this.icaoCode = icaoCode; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public BigDecimal getTasKt() { return tasKt; }
    public void setTasKt(BigDecimal tasKt) { this.tasKt = tasKt; }
    public BigDecimal getFuelFlowKgH() { return fuelFlowKgH; }
    public void setFuelFlowKgH(BigDecimal fuelFlowKgH) { this.fuelFlowKgH = fuelFlowKgH; }
    public Long getMtowKg() { return mtowKg; }
    public void setMtowKg(Long mtowKg) { this.mtowKg = mtowKg; }
    public Long getMlwKg() { return mlwKg; }
    public void setMlwKg(Long mlwKg) { this.mlwKg = mlwKg; }
    public Long getMzfwKg() { return mzfwKg; }
    public void setMzfwKg(Long mzfwKg) { this.mzfwKg = mzfwKg; }
    public Long getDowKg() { return dowKg; }
    public void setDowKg(Long dowKg) { this.dowKg = dowKg; }
    public Long getMaxFuelKg() { return maxFuelKg; }
    public void setMaxFuelKg(Long maxFuelKg) { this.maxFuelKg = maxFuelKg; }
    public Integer getRunwayLenM() { return runwayLenM; }
    public void setRunwayLenM(Integer runwayLenM) { this.runwayLenM = runwayLenM; }
}
