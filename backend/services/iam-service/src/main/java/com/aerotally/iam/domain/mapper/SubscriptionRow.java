package com.aerotally.iam.domain.mapper;

import java.time.OffsetDateTime;

public class SubscriptionRow {

    private String planCode;
    private String planName;
    private String features;
    private Integer calcQuota;
    private Integer quotaOverride;
    private String status;
    private OffsetDateTime startsAt;
    private OffsetDateTime endsAt;
    private Integer usedCalcCount;

    public String getPlanCode() {
        return planCode;
    }

    public void setPlanCode(String planCode) {
        this.planCode = planCode;
    }

    public String getPlanName() {
        return planName;
    }

    public void setPlanName(String planName) {
        this.planName = planName;
    }

    public String getFeatures() {
        return features;
    }

    public void setFeatures(String features) {
        this.features = features;
    }

    public Integer getCalcQuota() {
        return calcQuota;
    }

    public void setCalcQuota(Integer calcQuota) {
        this.calcQuota = calcQuota;
    }

    public Integer getQuotaOverride() {
        return quotaOverride;
    }

    public void setQuotaOverride(Integer quotaOverride) {
        this.quotaOverride = quotaOverride;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public OffsetDateTime getStartsAt() {
        return startsAt;
    }

    public void setStartsAt(OffsetDateTime startsAt) {
        this.startsAt = startsAt;
    }

    public OffsetDateTime getEndsAt() {
        return endsAt;
    }

    public void setEndsAt(OffsetDateTime endsAt) {
        this.endsAt = endsAt;
    }

    public Integer getUsedCalcCount() {
        return usedCalcCount;
    }

    public void setUsedCalcCount(Integer usedCalcCount) {
        this.usedCalcCount = usedCalcCount;
    }
}
