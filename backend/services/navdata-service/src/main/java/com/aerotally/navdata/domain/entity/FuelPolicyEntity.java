package com.aerotally.navdata.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("fuel_policy")
public class FuelPolicyEntity {

    @TableId(type = IdType.INPUT)
    private String id;
    private String name;
    private String params;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getParams() { return params; }
    public void setParams(String params) { this.params = params; }
}
