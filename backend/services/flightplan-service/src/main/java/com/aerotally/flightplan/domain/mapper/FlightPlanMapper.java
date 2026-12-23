package com.aerotally.flightplan.domain.mapper;

import com.aerotally.flightplan.domain.entity.FlightPlanEntity;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface FlightPlanMapper extends BaseMapper<FlightPlanEntity> {

    @Update("""
            UPDATE flight_plan
            SET origin_icao = #{originIcao},
                destination_icao = #{destinationIcao},
                aircraft_type = #{aircraftType},
                registration = #{registration},
                etd_utc = #{etdUtc},
                input_json = #{inputJson},
                updated_at = #{updatedAt},
                lock_version = lock_version + 1
            WHERE id = #{id}
              AND tenant_id = #{tenantId}
              AND deleted = FALSE
              AND status = 'DRAFT'
              AND lock_version = #{lockVersion}
            """)
    int updateDraft(@Param("id") long id,
                    @Param("tenantId") long tenantId,
                    @Param("originIcao") String originIcao,
                    @Param("destinationIcao") String destinationIcao,
                    @Param("aircraftType") String aircraftType,
                    @Param("registration") String registration,
                    @Param("etdUtc") java.time.Instant etdUtc,
                    @Param("inputJson") String inputJson,
                    @Param("updatedAt") java.time.Instant updatedAt,
                    @Param("lockVersion") int lockVersion);

    @Update("""
            UPDATE flight_plan
            SET status = #{status},
                updated_at = #{updatedAt},
                lock_version = lock_version + 1
            WHERE id = #{id}
              AND tenant_id = #{tenantId}
              AND deleted = FALSE
              AND status = #{expectedStatus}
            """)
    int updateStatus(@Param("id") long id,
                     @Param("tenantId") long tenantId,
                     @Param("expectedStatus") String expectedStatus,
                     @Param("status") String status,
                     @Param("updatedAt") java.time.Instant updatedAt);

    @Update("""
            UPDATE flight_plan
            SET deleted = TRUE,
                updated_at = #{updatedAt},
                lock_version = lock_version + 1
            WHERE id = #{id}
              AND tenant_id = #{tenantId}
              AND deleted = FALSE
              AND status = 'DRAFT'
            """)
    int softDeleteDraft(@Param("id") long id,
                        @Param("tenantId") long tenantId,
                        @Param("updatedAt") java.time.Instant updatedAt);

    @Update("""
            UPDATE flight_plan
            SET status = 'CALCULATED',
                current_version = #{version},
                updated_at = #{updatedAt},
                lock_version = lock_version + 1
            WHERE id = #{id}
              AND tenant_id = #{tenantId}
              AND deleted = FALSE
              AND status IN ('DRAFT', 'CALCULATED')
              AND current_version = #{previousVersion}
            """)
    int promoteCalculated(@Param("id") long id,
                          @Param("tenantId") long tenantId,
                          @Param("version") int version,
                          @Param("previousVersion") int previousVersion,
                          @Param("updatedAt") java.time.Instant updatedAt);
}
