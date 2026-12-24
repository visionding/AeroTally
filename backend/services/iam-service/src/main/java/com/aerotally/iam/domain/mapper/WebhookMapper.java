package com.aerotally.iam.domain.mapper;

import com.aerotally.iam.domain.entity.WebhookEntity;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface WebhookMapper extends BaseMapper<WebhookEntity> {
}
