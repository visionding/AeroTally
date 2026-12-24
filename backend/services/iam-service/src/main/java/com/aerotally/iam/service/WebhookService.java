package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.error.FieldIssue;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.iam.domain.entity.WebhookEntity;
import com.aerotally.iam.domain.mapper.WebhookMapper;
import com.aerotally.iam.generated.model.CreateWebhookRequest;
import com.aerotally.iam.generated.model.CreateWebhookResponse;
import com.aerotally.iam.generated.model.MessageResponse;
import com.aerotally.iam.generated.model.UpdateWebhookRequest;
import com.aerotally.iam.generated.model.Webhook;
import com.aerotally.iam.generated.model.WebhookEvent;
import com.aerotally.iam.generated.model.WebhookList;
import com.aerotally.iam.generated.model.WebhookTestResponse;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.net.URI;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Tenant webhook subscription management.
 */
@Service
public class WebhookService {

    private static final String ID_PREFIX = "wh";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int MAX_WEBHOOKS_PER_TENANT = 50;
    private static final Set<String> ALLOWED_EVENTS = Set.of("at-plan-calculated", "at-calc-finished");

    private final WebhookMapper webhookMapper;
    private final ObjectMapper objectMapper;
    private final WebhookDeliveryService webhookDeliveryService;

    public WebhookService(WebhookMapper webhookMapper,
                          ObjectMapper objectMapper,
                          WebhookDeliveryService webhookDeliveryService) {
        this.webhookMapper = webhookMapper;
        this.objectMapper = objectMapper;
        this.webhookDeliveryService = webhookDeliveryService;
    }

    public WebhookList list(AuthUser actor) {
        long tenantId = requireTenant(actor);
        List<Webhook> items = webhookMapper.selectList(new LambdaQueryWrapper<WebhookEntity>()
                        .eq(WebhookEntity::getTenantId, tenantId)
                        .orderByDesc(WebhookEntity::getCreatedAt)
                        .orderByDesc(WebhookEntity::getId))
                .stream()
                .map(this::toModel)
                .toList();
        return new WebhookList().items(items);
    }

    public CreateWebhookResponse create(AuthUser actor, CreateWebhookRequest request) {
        long tenantId = requireTenant(actor);
        if (request == null) {
            throw validation("request", "请求体不能为空");
        }
        String url = WebhookUrlValidator.validate(request.getUrl().toString(), "url");
        List<String> events = normalizeEvents(request.getEvents());
        Long count = webhookMapper.selectCount(new LambdaQueryWrapper<WebhookEntity>()
                .eq(WebhookEntity::getTenantId, tenantId));
        if (count != null && count >= MAX_WEBHOOKS_PER_TENANT) {
            throw new ApiException(ErrorCode.CONFLICT, "Webhook 数量已达上限");
        }
        String secret = "whsec_" + Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes(32));
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        WebhookEntity entity = new WebhookEntity();
        entity.setTenantId(tenantId);
        entity.setUrl(url);
        entity.setEvents(writeList(events));
        entity.setSecretHash(ApiKeyService.sha256(secret));
        entity.setStatus("ACTIVE");
        entity.setCreatedBy(actor.userId());
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        webhookMapper.insert(entity);
        return new CreateWebhookResponse().webhook(toModel(entity)).secret(secret);
    }

    public Webhook update(AuthUser actor, String rawId, UpdateWebhookRequest request) {
        long tenantId = requireTenant(actor);
        long id = decodeId(rawId);
        boolean hasEvents = request != null && request.getEvents() != null && !request.getEvents().isEmpty();
        if (request == null || (request.getUrl() == null && !hasEvents && request.getStatus() == null)) {
            throw validation("request", "至少提供 url、events 或 status 之一");
        }
        WebhookEntity entity = find(tenantId, id);
        if (request.getUrl() != null) {
            entity.setUrl(WebhookUrlValidator.validate(request.getUrl().toString(), "url"));
        }
        if (hasEvents) {
            entity.setEvents(writeList(normalizeEvents(request.getEvents())));
        }
        if (request.getStatus() != null) {
            entity.setStatus(request.getStatus() == UpdateWebhookRequest.StatusEnum.ACTIVE ? "ACTIVE" : "DISABLED");
        }
        entity.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        webhookMapper.updateById(entity);
        return toModel(entity);
    }

    public MessageResponse delete(AuthUser actor, String rawId) {
        long tenantId = requireTenant(actor);
        long id = decodeId(rawId);
        WebhookEntity entity = find(tenantId, id);
        webhookMapper.deleteById(entity.getId());
        return new MessageResponse().message("Webhook 已删除");
    }

    public WebhookTestResponse test(AuthUser actor, String rawId) {
        long tenantId = requireTenant(actor);
        long id = decodeId(rawId);
        WebhookEntity entity = find(tenantId, id);
        WebhookDeliveryService.TestDeliveryResult result = webhookDeliveryService.deliverTest(entity);
        WebhookTestResponse response = new WebhookTestResponse()
                .delivered(result.delivered())
                .event(result.event())
                .deliveryId(result.deliveryId())
                .message(result.message());
        if (result.httpStatus() != null) {
            response.setHttpStatus(result.httpStatus());
        }
        return response;
    }

    private WebhookEntity find(long tenantId, long id) {
        WebhookEntity entity = webhookMapper.selectOne(new LambdaQueryWrapper<WebhookEntity>()
                .eq(WebhookEntity::getId, id)
                .eq(WebhookEntity::getTenantId, tenantId));
        if (entity == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "Webhook 不存在");
        }
        return entity;
    }

    private Webhook toModel(WebhookEntity entity) {
        Webhook model = new Webhook();
        model.setId(PublicId.encode(ID_PREFIX, entity.getId()));
        model.setUrl(URI.create(entity.getUrl()));
        model.setEvents(readList(entity.getEvents()).stream().map(WebhookEvent::fromValue).toList());
        model.setStatus("ACTIVE".equals(entity.getStatus()) ? Webhook.StatusEnum.ACTIVE : Webhook.StatusEnum.DISABLED);
        model.setCreatedAt(entity.getCreatedAt());
        model.setUpdatedAt(entity.getUpdatedAt());
        return model;
    }

    private List<String> normalizeEvents(java.util.Collection<WebhookEvent> requested) {
        if (requested == null || requested.isEmpty()) {
            throw validation("events", "至少订阅一个事件");
        }
        Set<String> events = new LinkedHashSet<>();
        for (WebhookEvent event : requested) {
            if (event == null) {
                continue;
            }
            String value = event.getValue();
            if (!ALLOWED_EVENTS.contains(value)) {
                throw validation("events", "包含不支持的事件：" + value);
            }
            events.add(value);
        }
        if (events.isEmpty()) {
            throw validation("events", "至少订阅一个事件");
        }
        return List.copyOf(events);
    }

    private String writeList(List<String> values) {
        try {
            return objectMapper.writeValueAsString(values);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize webhook events", ex);
        }
    }

    private List<String> readList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() { });
        } catch (JsonProcessingException ex) {
            return List.of();
        }
    }

    private static long requireTenant(AuthUser actor) {
        if (actor == null || actor.tenantId() == null) {
            throw new ApiException(ErrorCode.FORBIDDEN, "请先选择租户");
        }
        return actor.tenantId();
    }

    private static long decodeId(String rawId) {
        try {
            return PublicId.decode(ID_PREFIX, rawId);
        } catch (IllegalArgumentException ex) {
            throw new ApiException(ErrorCode.NOT_FOUND, "Webhook 不存在");
        }
    }

    private static ApiException validation(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败", List.of(new FieldIssue(field, message)));
    }

    private static byte[] randomBytes(int size) {
        byte[] bytes = new byte[size];
        RANDOM.nextBytes(bytes);
        return bytes;
    }
}
