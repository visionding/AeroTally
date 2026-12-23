package com.aerotally.flightplan.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.auth.SecurityUtils;
import com.aerotally.common.security.tenant.TenantContext;
import com.aerotally.flightplan.client.NavdataClient;
import com.aerotally.flightplan.domain.entity.AircraftRegistrationEntity;
import com.aerotally.flightplan.domain.mapper.AircraftRegistrationMapper;
import com.aerotally.flightplan.generated.model.CreateFleetAircraftRequest;
import com.aerotally.flightplan.generated.model.FleetAircraft;
import com.aerotally.flightplan.generated.model.FleetAircraftList;
import com.aerotally.flightplan.generated.model.FleetAircraftStatus;
import com.aerotally.flightplan.generated.model.MessageResponse;
import com.aerotally.flightplan.generated.model.UpdateFleetAircraftRequest;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class FleetAircraftService {

    private static final String ID_PREFIX = "ac";
    private static final Pattern REGISTRATION_PATTERN = Pattern.compile("^[A-Z0-9-]{2,10}$");
    private static final Set<String> STATUSES = Set.of("ACTIVE", "INACTIVE");

    private final AircraftRegistrationMapper mapper;
    private final NavdataClient navdataClient;

    public FleetAircraftService(AircraftRegistrationMapper mapper, NavdataClient navdataClient) {
        this.mapper = mapper;
        this.navdataClient = navdataClient;
    }

    public FleetAircraftList list(String aircraftTypeId, String status) {
        long tenantId = requireTenantId();
        String typeFilter = aircraftTypeId == null || aircraftTypeId.isBlank()
                ? null : aircraftTypeId.trim().toUpperCase(Locale.ROOT);
        String statusFilter = null;
        if (status != null && !status.isBlank()) {
            statusFilter = normalizeStatus(status);
        }
        LambdaQueryWrapper<AircraftRegistrationEntity> query = new LambdaQueryWrapper<AircraftRegistrationEntity>()
                .eq(AircraftRegistrationEntity::getTenantId, tenantId);
        if (typeFilter != null) {
            query.eq(AircraftRegistrationEntity::getAircraftTypeId, typeFilter);
        }
        if (statusFilter != null) {
            query.eq(AircraftRegistrationEntity::getStatus, statusFilter);
        }
        query.orderByAsc(AircraftRegistrationEntity::getRegistration);
        List<FleetAircraft> items = mapper.selectList(query).stream().map(this::toModel).toList();
        FleetAircraftList result = new FleetAircraftList();
        result.setItems(items);
        return result;
    }

    public FleetAircraft create(CreateFleetAircraftRequest request) {
        long tenantId = requireTenantId();
        if (request == null) {
            throw validation("request", "请求参数不能为空");
        }
        String registration = normalizeRegistration(request.getRegistration());
        String aircraftTypeId = normalizeAircraftType(request.getAircraftTypeId());
        String status = request.getStatus() == null
                ? "ACTIVE" : normalizeStatus(request.getStatus().getValue());
        navdataClient.validateAircraftType(aircraftTypeId);
        ensureUnique(tenantId, registration, null);
        Instant now = Instant.now();
        AircraftRegistrationEntity entity = new AircraftRegistrationEntity();
        entity.setTenantId(tenantId);
        entity.setRegistration(registration);
        entity.setAircraftTypeId(aircraftTypeId);
        entity.setStatus(status);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        try {
            mapper.insert(entity);
        } catch (DataIntegrityViolationException ex) {
            throw new ApiException(ErrorCode.CONFLICT, "机号已存在");
        }
        return toModel(entity);
    }

    public FleetAircraft update(String publicId, UpdateFleetAircraftRequest request) {
        long tenantId = requireTenantId();
        if (request == null) {
            throw validation("request", "请求参数不能为空");
        }
        AircraftRegistrationEntity entity = findEntity(tenantId, publicId);
        boolean changed = false;
        if (request.getRegistration() != null) {
            String registration = normalizeRegistration(request.getRegistration());
            if (!registration.equals(entity.getRegistration())) {
                ensureUnique(tenantId, registration, entity.getId());
                entity.setRegistration(registration);
                changed = true;
            }
        }
        if (request.getAircraftTypeId() != null) {
            String aircraftTypeId = normalizeAircraftType(request.getAircraftTypeId());
            if (!aircraftTypeId.equals(entity.getAircraftTypeId())) {
                navdataClient.validateAircraftType(aircraftTypeId);
                entity.setAircraftTypeId(aircraftTypeId);
                changed = true;
            }
        }
        if (request.getStatus() != null) {
            String status = normalizeStatus(request.getStatus().getValue());
            if (!status.equals(entity.getStatus())) {
                entity.setStatus(status);
                changed = true;
            }
        }
        if (!changed) {
            return toModel(entity);
        }
        entity.setUpdatedAt(Instant.now());
        try {
            int updated = mapper.update(entity, new LambdaUpdateWrapper<AircraftRegistrationEntity>()
                    .eq(AircraftRegistrationEntity::getId, entity.getId())
                    .eq(AircraftRegistrationEntity::getTenantId, tenantId));
            if (updated == 0) {
                throw notFound();
            }
        } catch (DataIntegrityViolationException ex) {
            throw new ApiException(ErrorCode.CONFLICT, "机号已存在");
        }
        return toModel(entity);
    }

    public MessageResponse delete(String publicId) {
        long tenantId = requireTenantId();
        AircraftRegistrationEntity entity = findEntity(tenantId, publicId);
        if (!"INACTIVE".equals(entity.getStatus())) {
            entity.setStatus("INACTIVE");
            entity.setUpdatedAt(Instant.now());
            mapper.update(entity, new LambdaUpdateWrapper<AircraftRegistrationEntity>()
                    .eq(AircraftRegistrationEntity::getId, entity.getId())
                    .eq(AircraftRegistrationEntity::getTenantId, tenantId));
        }
        MessageResponse response = new MessageResponse();
        response.setMessage("机号已停用");
        return response;
    }

    private AircraftRegistrationEntity findEntity(long tenantId, String publicId) {
        long id;
        try {
            id = PublicId.decode(ID_PREFIX, publicId);
        } catch (IllegalArgumentException ex) {
            throw notFound();
        }
        AircraftRegistrationEntity entity = mapper.selectOne(
                new LambdaQueryWrapper<AircraftRegistrationEntity>()
                        .eq(AircraftRegistrationEntity::getId, id)
                        .eq(AircraftRegistrationEntity::getTenantId, tenantId));
        if (entity == null) {
            throw notFound();
        }
        return entity;
    }

    private void ensureUnique(long tenantId, String registration, Long excludeId) {
        LambdaQueryWrapper<AircraftRegistrationEntity> query = new LambdaQueryWrapper<AircraftRegistrationEntity>()
                .eq(AircraftRegistrationEntity::getTenantId, tenantId)
                .eq(AircraftRegistrationEntity::getRegistration, registration);
        if (excludeId != null) {
            query.ne(AircraftRegistrationEntity::getId, excludeId);
        }
        if (mapper.selectCount(query) > 0) {
            throw new ApiException(ErrorCode.CONFLICT, "机号已存在");
        }
    }

    private FleetAircraft toModel(AircraftRegistrationEntity entity) {
        FleetAircraft model = new FleetAircraft();
        model.setId(PublicId.encode(ID_PREFIX, entity.getId()));
        model.setRegistration(entity.getRegistration());
        model.setAircraftTypeId(entity.getAircraftTypeId());
        model.setStatus(FleetAircraftStatus.fromValue(entity.getStatus()));
        model.setCreatedAt(entity.getCreatedAt().atOffset(ZoneOffset.UTC));
        model.setUpdatedAt(entity.getUpdatedAt().atOffset(ZoneOffset.UTC));
        return model;
    }

    private static String normalizeRegistration(String raw) {
        String registration = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!REGISTRATION_PATTERN.matcher(registration).matches()) {
            throw validation("registration", "注册号必须为 2–10 位大写字母、数字或连字符");
        }
        return registration;
    }

    private static String normalizeAircraftType(String raw) {
        String aircraftTypeId = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (aircraftTypeId.isEmpty() || aircraftTypeId.length() > 16) {
            throw validation("aircraftTypeId", "机型不能为空且不超过 16 位");
        }
        return aircraftTypeId;
    }

    private static String normalizeStatus(String raw) {
        String status = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!STATUSES.contains(status)) {
            throw validation("status", "状态必须为 ACTIVE 或 INACTIVE");
        }
        return status;
    }

    private static long requireTenantId() {
        TenantContext.Context tenant = TenantContext.current();
        if (tenant == null || tenant.tenantId() == null) {
            throw new ApiException(ErrorCode.FORBIDDEN, "请先选择租户");
        }
        AuthUser user = SecurityUtils.currentUser()
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效"));
        if (user.userId() <= 0) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效");
        }
        return tenant.tenantId();
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, "机号不存在");
    }

    private static ApiException validation(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                List.of(new FieldIssue(field, message)));
    }
}
