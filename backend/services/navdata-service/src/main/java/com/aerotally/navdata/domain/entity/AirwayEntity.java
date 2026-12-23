package com.aerotally.navdata.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("airway")
public class AirwayEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String designator;
    private String type;
    private Integer lowerFt;
    private Integer upperFt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getDesignator() { return designator; }
    public void setDesignator(String designator) { this.designator = designator; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public Integer getLowerFt() { return lowerFt; }
    public void setLowerFt(Integer lowerFt) { this.lowerFt = lowerFt; }
    public Integer getUpperFt() { return upperFt; }
    public void setUpperFt(Integer upperFt) { this.upperFt = upperFt; }
}
