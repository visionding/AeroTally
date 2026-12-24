package com.aerotally.navdata.web;

import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.navdata.generated.api.AiracApi;
import com.aerotally.navdata.generated.model.AiracCycleList;
import com.aerotally.navdata.generated.model.AiracCycleListResult;
import com.aerotally.navdata.generated.model.AiracCycleResult;
import com.aerotally.navdata.generated.model.AiracImportJobResult;
import com.aerotally.navdata.service.AiracService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.OffsetDateTime;

@RestController
public class AiracController implements AiracApi {

    private final AiracService airacService;

    public AiracController(AiracService airacService) {
        this.airacService = airacService;
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:read')")
    public ResponseEntity<AiracCycleListResult> listAiracCycles() {
        AiracCycleList data = new AiracCycleList();
        data.setItems(airacService.listCycles());
        AiracCycleListResult body = new AiracCycleListResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(data);
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:write')")
    public ResponseEntity<AiracImportJobResult> createAiracImport(MultipartFile file, String airacCode,
                                                                  OffsetDateTime effectiveFrom,
                                                                  OffsetDateTime effectiveTo) {
        AiracImportJobResult body = new AiracImportJobResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(airacService.importFile(file, airacCode, effectiveFrom, effectiveTo));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:write')")
    public ResponseEntity<AiracImportJobResult> getAiracImport(String id) {
        AiracImportJobResult body = new AiracImportJobResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(airacService.getImport(id));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:write')")
    public ResponseEntity<AiracCycleResult> publishAiracCycle(String id) {
        AiracCycleResult body = new AiracCycleResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(airacService.publish(id));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }
}
