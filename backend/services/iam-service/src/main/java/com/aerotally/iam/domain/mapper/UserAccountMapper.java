package com.aerotally.iam.domain.mapper;

import com.aerotally.iam.domain.entity.UserAccount;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface UserAccountMapper extends BaseMapper<UserAccount> {

    @Update("""
            UPDATE user_account
            SET token_version = token_version + 1,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{userId}
            """)
    int incrementTokenVersion(@Param("userId") long userId);
}
