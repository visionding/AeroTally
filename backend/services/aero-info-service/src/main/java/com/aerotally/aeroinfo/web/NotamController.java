package com.aerotally.aeroinfo.web;

import com.aerotally.aeroinfo.generated.api.NotamsApi;
import com.aerotally.aeroinfo.generated.model.Notam;
import com.aerotally.aeroinfo.generated.model.NotamPage;
import com.aerotally.aeroinfo.generated.model.NotamPageResult;
import com.aerotally.aeroinfo.notam.NotamProvider;
import com.aerotally.aeroinfo.notam.NotamRecord;
import com.aerotally.aeroinfo.ops.SyncRunTracker;
import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.trace.TraceContext;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

@RestController
public class NotamController implements NotamsApi {

    private static final List<String> DEFAULT_STATIONS = List.of("ZSPD", "ZBAA", "ZGGG", "ZUUU", "ZUCK");

    private final NotamProvider notamProvider;
    private final SyncRunTracker syncRunTracker;

    public NotamController(NotamProvider notamProvider, SyncRunTracker syncRunTracker) {
        this.notamProvider = notamProvider;
        this.syncRunTracker = syncRunTracker;
    }

    @Override
    @PreAuthorize("hasAuthority('navdata:read')")
    public ResponseEntity<NotamPageResult> listNotams(String airport, Integer page, Integer size) {
        int pageNo = page == null ? 1 : page;
        int pageSize = size == null ? 20 : size;
        if (pageNo < 1) {
            throw ApiException.validation("page", "page 必须 >= 1");
        }
        if (pageSize < 1 || pageSize > 100) {
            throw ApiException.validation("size", "size 必须在 1..100 之间");
        }
        if (airport != null && !airport.matches("^[A-Z]{4}$")) {
            throw ApiException.validation("airport", "机场必须为 4 位大写 ICAO 代码");
        }

        Instant now = Instant.now().truncatedTo(ChronoUnit.HOURS);
        List<String> stations = airport == null ? DEFAULT_STATIONS : List.of(airport);
        List<NotamRecord> all = syncRunTracker.track("NOTAM", notamProvider.source(),
                () -> notamProvider.forStations(stations, now, now.plus(24, ChronoUnit.HOURS)), List::size);
        long offset = (long) (pageNo - 1) * pageSize;
        int from = (int) Math.min(offset, all.size());
        int to = (int) Math.min((long) from + pageSize, all.size());

        NotamPage data = new NotamPage();
        data.setItems(all.subList(from, to).stream().map(NotamController::toNotam).toList());
        data.setPage(pageNo);
        data.setSize(pageSize);
        data.setTotal((long) all.size());

        NotamPageResult body = new NotamPageResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(data);
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    static Notam toNotam(NotamRecord record) {
        Notam notam = new Notam();
        notam.setId(record.id());
        notam.setAirportIcao(record.airportIcao());
        notam.setFir(record.fir());
        notam.setClassification(record.classification());
        notam.setValidFrom(OffsetDateTime.ofInstant(record.validFrom(), ZoneOffset.UTC));
        notam.setValidTo(OffsetDateTime.ofInstant(record.validTo(), ZoneOffset.UTC));
        notam.setText(record.text());
        notam.setSource(record.source());
        notam.setStale(record.stale());
        return notam;
    }
}
