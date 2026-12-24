package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.iam.domain.entity.NotificationEntity;
import com.aerotally.iam.domain.mapper.NotificationMapper;
import com.aerotally.iam.domain.mapper.TenantMemberMapper;
import com.aerotally.iam.generated.model.Notification;
import com.aerotally.iam.generated.model.NotificationList;
import com.aerotally.iam.generated.model.ReadAllNotificationsResponse;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Per-user in-app notifications produced from domain events and scoped to tenant.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private static final String ID_PREFIX = "ntf";
    private static final String TYPE_PLAN_CALCULATED = "PLAN_CALCULATED";
    private static final int MAX_PAGE = 10_000;

    private final NotificationMapper notificationMapper;
    private final TenantMemberMapper tenantMemberMapper;
    private final ObjectMapper objectMapper;

    public NotificationService(NotificationMapper notificationMapper,
                               TenantMemberMapper tenantMemberMapper,
                               ObjectMapper objectMapper) {
        this.notificationMapper = notificationMapper;
        this.tenantMemberMapper = tenantMemberMapper;
        this.objectMapper = objectMapper;
    }

    public NotificationList list(AuthUser actor, Boolean unreadOnly, Integer page, Integer size) {
        long tenantId = requireTenant(actor);
        long userId = requireUser(actor);
        int pageNo = page == null ? 1 : page;
        int pageSize = size == null ? 20 : size;
        if (pageNo < 1 || pageNo > MAX_PAGE) {
            throw validation("page", "page 必须在 1.." + MAX_PAGE + " 之间");
        }
        if (pageSize < 1 || pageSize > 100) {
            throw validation("size", "size 必须在 1..100 之间");
        }
        boolean onlyUnread = Boolean.TRUE.equals(unreadOnly);
        long total = onlyUnread
                ? notificationMapper.countUnreadByUser(tenantId, userId)
                : notificationMapper.countByUser(tenantId, userId);
        long unreadCount = notificationMapper.countUnreadByUser(tenantId, userId);
        long offset = (long) (pageNo - 1) * pageSize;
        List<NotificationEntity> rows = offset >= total
                ? List.of()
                : (onlyUnread
                ? notificationMapper.findUnreadPage(tenantId, userId, pageSize, offset)
                : notificationMapper.findPage(tenantId, userId, pageSize, offset));
        return new NotificationList()
                .items(rows.stream().map(NotificationService::toModel).toList())
                .page(pageNo)
                .size(pageSize)
                .total((int) Math.min(Integer.MAX_VALUE, total))
                .unreadCount((int) Math.min(Integer.MAX_VALUE, unreadCount));
    }

    public Notification markRead(AuthUser actor, String rawId) {
        long tenantId = requireTenant(actor);
        long userId = requireUser(actor);
        long id;
        try {
            id = PublicId.decode(ID_PREFIX, rawId);
        } catch (IllegalArgumentException ex) {
            throw new ApiException(ErrorCode.NOT_FOUND, "通知不存在");
        }
        NotificationEntity entity = notificationMapper.selectOne(new LambdaQueryWrapper<NotificationEntity>()
                .eq(NotificationEntity::getId, id)
                .eq(NotificationEntity::getTenantId, tenantId)
                .eq(NotificationEntity::getUserId, userId));
        if (entity == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "通知不存在");
        }
        if (entity.getReadAt() == null) {
            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
            notificationMapper.markRead(id, tenantId, userId, now);
            entity.setReadAt(now);
        }
        return toModel(entity);
    }

    public ReadAllNotificationsResponse markAllRead(AuthUser actor) {
        long tenantId = requireTenant(actor);
        long userId = requireUser(actor);
        int updated = notificationMapper.markAllRead(tenantId, userId, OffsetDateTime.now(ZoneOffset.UTC));
        return new ReadAllNotificationsResponse().updated(updated);
    }

    /**
     * Creates notifications for all active tenant members when a plan-calculated event arrives.
     * Returns the number of notifications created.
     */
    public int handleEvent(String payloadJson) {
        JsonNode node;
        try {
            node = objectMapper.readTree(payloadJson);
        } catch (Exception ex) {
            log.warn("Ignoring malformed notification event payload: {}", ex.getMessage());
            return 0;
        }
        String event = node.path("event").asText("");
        if (!"at-plan-calculated".equals(event)) {
            return 0;
        }
        String tenantPublicId = node.path("tenantId").asText("");
        long tenantId;
        try {
            tenantId = PublicId.decode("tn", tenantPublicId);
        } catch (IllegalArgumentException ex) {
            log.warn("Ignoring notification event with invalid tenantId {}", tenantPublicId);
            return 0;
        }
        JsonNode data = node.path("data");
        String planId = data.path("planId").asText("");
        String planNo = data.path("planNo").asText(planId);
        String origin = data.path("origin").asText("");
        String destination = data.path("destination").asText("");
        String version = data.path("version").asText("");
        if (planId.isBlank()) {
            return 0;
        }
        String title = "飞行计划计算完成";
        StringBuilder body = new StringBuilder("计划 ")
                .append(planNo)
                .append("（")
                .append(origin)
                .append(" → ")
                .append(destination)
                .append("）");
        if (!version.isBlank()) {
            body.append(" 第 ").append(version).append(" 版");
        }
        body.append("计算完成");
        String bodyText = truncate(body.toString(), 1000);
        List<Long> userIds = tenantMemberMapper.findActiveUserIdsByTenant(tenantId);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        int created = 0;
        for (Long userId : userIds) {
            if (userId == null) {
                continue;
            }
            NotificationEntity entity = new NotificationEntity();
            entity.setTenantId(tenantId);
            entity.setUserId(userId);
            entity.setType(TYPE_PLAN_CALCULATED);
            entity.setTitle(title);
            entity.setBody(bodyText);
            entity.setResourceType("flight_plan");
            entity.setResourceId(planId);
            entity.setCreatedAt(now);
            notificationMapper.insert(entity);
            created += 1;
        }
        return created;
    }

    private static Notification toModel(NotificationEntity entity) {
        Notification model = new Notification()
                .id(PublicId.encode(ID_PREFIX, entity.getId()))
                .type(Notification.TypeEnum.PLAN_CALCULATED)
                .title(entity.getTitle())
                .body(entity.getBody())
                .read(entity.getReadAt() != null)
                .createdAt(entity.getCreatedAt());
        if (entity.getResourceType() != null) {
            model.setResourceType(entity.getResourceType());
        }
        if (entity.getResourceId() != null) {
            model.setResourceId(entity.getResourceId());
        }
        return model;
    }

    private static String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private static long requireTenant(AuthUser actor) {
        if (actor == null || actor.tenantId() == null) {
            throw new ApiException(ErrorCode.FORBIDDEN, "当前会话未绑定租户");
        }
        return actor.tenantId();
    }

    private static long requireUser(AuthUser actor) {
        if (actor == null || actor.userId() <= 0) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效");
        }
        return actor.userId();
    }

    private static ApiException validation(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                List.of(new FieldIssue(field, message)));
    }
}
