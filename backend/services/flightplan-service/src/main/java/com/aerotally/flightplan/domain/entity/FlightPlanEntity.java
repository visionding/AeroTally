package com.aerotally.flightplan.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.Instant;

@TableName("flight_plan")
public class FlightPlanEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String publicId;
    private Long tenantId;
    private String planNo;
    private String originIcao;
    private String destinationIcao;
    private String aircraftType;
    private String registration;
    private Instant etdUtc;
    private String inputJson;
    private String status;
    private Integer currentVersion;
    private Long createdBy;
    private Instant createdAt;
    private Instant updatedAt;
    private Boolean deleted;
    private Integer lockVersion;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getPublicId() { return publicId; }
    public void setPublicId(String publicId) { this.publicId = publicId; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public String getPlanNo() { return planNo; }
    public void setPlanNo(String planNo) { this.planNo = planNo; }
    public String getOriginIcao() { return originIcao; }
    public void setOriginIcao(String originIcao) { this.originIcao = originIcao; }
    public String getDestinationIcao() { return destinationIcao; }
    public void setDestinationIcao(String destinationIcao) { this.destinationIcao = destinationIcao; }
    public String getAircraftType() { return aircraftType; }
    public void setAircraftType(String aircraftType) { this.aircraftType = aircraftType; }
    public String getRegistration() { return registration; }
    public void setRegistration(String registration) { this.registration = registration; }
    public Instant getEtdUtc() { return etdUtc; }
    public void setEtdUtc(Instant etdUtc) { this.etdUtc = etdUtc; }
    public String getInputJson() { return inputJson; }
    public void setInputJson(String inputJson) { this.inputJson = inputJson; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getCurrentVersion() { return currentVersion; }
    public void setCurrentVersion(Integer currentVersion) { this.currentVersion = currentVersion; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public Boolean getDeleted() { return deleted; }
    public void setDeleted(Boolean deleted) { this.deleted = deleted; }
    public Integer getLockVersion() { return lockVersion; }
    public void setLockVersion(Integer lockVersion) { this.lockVersion = lockVersion; }
}
