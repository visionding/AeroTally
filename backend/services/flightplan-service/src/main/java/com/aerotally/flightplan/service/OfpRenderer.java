package com.aerotally.flightplan.service;

import com.aerotally.flightplan.generated.model.AlternateResult;
import com.aerotally.flightplan.generated.model.CalculationResultView;
import com.aerotally.flightplan.generated.model.FlightPlanInput;
import com.aerotally.flightplan.generated.model.FuelBreakdown;
import com.aerotally.flightplan.generated.model.LegResult;
import com.aerotally.flightplan.generated.model.Warning;
import com.aerotally.flightplan.generated.model.WeightResult;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class OfpRenderer {

    public record OfpDocument(
            String planNo,
            String status,
            int version,
            FlightPlanInput input,
            CalculationResultView result) {
    }

    public String renderHtml(OfpDocument doc) {
        CalculationResultView result = doc.result();
        FlightPlanInput input = doc.input();
        StringBuilder sb = new StringBuilder(8192);
        sb.append("<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">")
                .append("<title>OFP ").append(escape(doc.planNo())).append("</title>")
                .append("<style>body{font-family:-apple-system,Segoe UI,Helvetica,Arial,sans-serif;margin:32px;color:#172033}")
                .append("h1{font-size:22px;margin:0 0 6px}h2{font-size:15px;margin:26px 0 8px;border-bottom:1px solid #d9dee8;padding-bottom:4px}")
                .append("table{border-collapse:collapse;width:100%;font-size:12px;margin:8px 0}")
                .append("th,td{border:1px solid #d9dee8;padding:5px 7px;text-align:left}th{background:#f3f5f9}")
                .append(".meta{color:#5b6475;font-size:12px}.disclaimer{background:#fff4e5;border:1px solid #f0b35a;padding:10px 12px;border-radius:6px;margin:14px 0;font-weight:600}")
                .append(".warn{color:#a15c00}.error{color:#b42318}.info{color:#35506b}")
                .append("</style></head><body>");
        sb.append("<h1>航筹 AeroTally · 计算机飞行计划 OFP</h1>");
        sb.append("<div class=\"meta\">计划号 ").append(escape(doc.planNo()))
                .append(" · 版本 v").append(doc.version())
                .append(" · 状态 ").append(escape(doc.status()))
                .append(" · 计算时间 ").append(result.getMeta() == null ? "" : escape(String.valueOf(result.getMeta().getCalculatedAt())))
                .append(" · AIRAC ").append(result.getMeta() == null ? "" : escape(String.valueOf(result.getMeta().getNavdataCycle())))
                .append("</div>");
        sb.append("<div class=\"disclaimer\">DEMO DATA NOT FOR DISPATCH — 演示计算结果，非适航、非签派放行依据。</div>");
        sb.append("<h2>基本信息</h2><table><tbody>");
        row(sb, "航线", escape(input.getOrigin()) + " → " + escape(input.getDestination()));
        row(sb, "ETD (UTC)", escape(String.valueOf(input.getEtdUtc())));
        row(sb, "航路模式", escape(String.valueOf(input.getRouteMode())));
        row(sb, "航路", escape(input.getRouteText() == null ? "—" : input.getRouteText()));
        row(sb, "机型 / 机号", escape(input.getAircraftType()) + " / " + escape(input.getRegistration() == null ? "—" : input.getRegistration()));
        row(sb, "业载 / 成本指数 / 巡航高度",
                input.getPayloadKg() + " kg / CI " + input.getCostIndex() + " / " + input.getCruiseAltitudeFt() + " ft");
        row(sb, "燃油政策", escape(input.getFuelPolicyId()) + "，额外油 " + input.getExtraFuelKg() + " kg");
        row(sb, "备降", input.getAlternateIcao() == null ? "自动推荐（半径 " + input.getAlternateRadiusNm() + " NM）"
                : escape(input.getAlternateIcao()) + "（半径 " + input.getAlternateRadiusNm() + " NM）");
        row(sb, "ETOPS", input.getEtopsMinutes() == null || input.getEtopsMinutes() == 0
                ? "关闭" : input.getEtopsMinutes() + " 分钟（演示级评估）");
        sb.append("</tbody></table>");

        sb.append("<h2>摘要</h2><table><tbody>");
        row(sb, "总距离", result.getSummary().getDistanceNm() + " NM");
        row(sb, "空中时间 / 总时间", result.getSummary().getFlightTimeMin() + " min / " + result.getSummary().getBlockTimeMin() + " min");
        row(sb, "起飞油 / 航程油 / 着陆剩余油",
                result.getSummary().getTakeoffFuelKg() + " kg / " + result.getSummary().getTripFuelKg()
                        + " kg / " + result.getSummary().getLandingFuelKg() + " kg");
        sb.append("</tbody></table>");

        FuelBreakdown fuel = result.getFuel();
        sb.append("<h2>燃油分解</h2><table><tbody>");
        row(sb, "滑行 / 航程 / 应急", fuel.getTaxiKg() + " / " + fuel.getTripKg() + " / " + fuel.getContingencyKg() + " kg");
        row(sb, "备降 / 最终储备 / 额外 / 带油",
                fuel.getAlternateKg() + " / " + fuel.getFinalReserveKg() + " / " + fuel.getExtraKg()
                        + " / " + fuel.getTankeringKg() + " kg");
        row(sb, "起飞油 / 着陆油", fuel.getTakeoffFuelKg() + " kg / " + fuel.getLandingFuelKg() + " kg");
        sb.append("</tbody></table>");

        WeightResult weight = result.getWeight();
        sb.append("<h2>重量与限制</h2><table><tbody>");
        row(sb, "DOW / ZFW / TOW / LW",
                weight.getDowKg() + " / " + weight.getZfwKg() + " / " + weight.getTowKg() + " / " + weight.getLwKg() + " kg");
        row(sb, "MZFW / MLW / MTOW",
                weight.getMzfwKg() + " / " + weight.getMlwKg() + " / " + weight.getMtowKg() + " kg");
        row(sb, "限制校验", (Boolean.TRUE.equals(weight.getLimitsOk()) ? "通过" : "超限")
                + "，限重因素 " + (weight.getLimitingFactor() == null ? "—" : weight.getLimitingFactor().getValue())
                + "，最大业载 " + weight.getMaxPayloadKg() + " kg");
        row(sb, "重心", weight.getCgStatus() + " / " + (weight.getCgPct() == null ? "未计算" : weight.getCgPct() + "%"));
        row(sb, "起降跑道", weight.getTakeoffRunway() + " (" + weight.getTakeoffRunwayLengthM() + " m) / "
                + weight.getLandingRunway() + " (" + weight.getLandingRunwayLengthM() + " m)，要求 " + weight.getRequiredRunwayLengthM() + " m");
        sb.append("</tbody></table>");

        sb.append("<h2>航路分段</h2><table><thead><tr><th>#</th><th>From</th><th>To</th><th>Airway</th>")
                .append("<th>距离 NM</th><th>真航向</th><th>风</th><th>GS kt</th><th>时间 min</th><th>燃油 kg</th><th>高度 ft</th></tr></thead><tbody>");
        for (LegResult leg : result.getLegs()) {
            sb.append("<tr><td>").append(leg.getSeq()).append("</td><td>").append(escape(leg.getFrom()))
                    .append("</td><td>").append(escape(leg.getTo()))
                    .append("</td><td>").append(escape(leg.getAirway() == null ? "DCT" : leg.getAirway()))
                    .append("</td><td>").append(leg.getDistanceNm())
                    .append("</td><td>").append(leg.getTrueCourseDeg())
                    .append("</td><td>").append(leg.getWindDirDeg()).append("/").append(leg.getWindKt())
                    .append("</td><td>").append(leg.getGroundSpeedKt())
                    .append("</td><td>").append(leg.getTimeMin())
                    .append("</td><td>").append(leg.getFuelKg())
                    .append("</td><td>").append(leg.getAltitudeFt()).append("</td></tr>");
        }
        sb.append("</tbody></table>");

        sb.append("<h2>备降场 Top 3</h2><table><thead><tr><th>Rank</th><th>ICAO</th><th>名称</th><th>距离 NM</th>")
                .append("<th>天气可用</th><th>评分</th><th>说明</th></tr></thead><tbody>");
        if (result.getAlternates().isEmpty()) {
            sb.append("<tr><td colspan=\"7\">无满足条件的备降场</td></tr>");
        }
        for (AlternateResult alt : result.getAlternates()) {
            sb.append("<tr><td>").append(alt.getRank()).append("</td><td>").append(escape(alt.getIcao()))
                    .append("</td><td>").append(escape(alt.getName())).append("</td><td>").append(alt.getDistanceNm())
                    .append("</td><td>").append(Boolean.TRUE.equals(alt.getWeatherOk()) ? "是" : "否")
                    .append("</td><td>").append(alt.getScore()).append("</td><td>").append(escape(alt.getReason()))
                    .append("</td></tr>");
        }
        sb.append("</tbody></table>");

        if (result.getEtops() != null) {
            var etops = result.getEtops();
            sb.append("<h2>ETOPS 评估（演示级）</h2><table><tbody>");
            if (!Boolean.TRUE.equals(etops.getEnabled())) {
                row(sb, "状态", "未启用（etopsMinutes=0）");
            } else {
                row(sb, "规则时间 / 改航速度 / 半径", etops.getRuleTimeMin() + " min / "
                        + etops.getDiversionSpeedKt() + " kt / " + etops.getRadiusNm() + " NM");
                row(sb, "最大改航距离 / 时间",
                        (etops.getMaxDiversionDistanceNm() == null ? "—" : etops.getMaxDiversionDistanceNm() + " NM")
                                + " / " + (etops.getMaxDiversionTimeMin() == null ? "—" : etops.getMaxDiversionTimeMin() + " min"));
                row(sb, "评估结论", (Boolean.TRUE.equals(etops.getWithinLimit()) ? "符合限制" : "超出限制")
                        + "，合格机场 " + etops.getSuitableAirportCount() + " 个");
                if (etops.getCriticalPoint() != null) {
                    var critical = etops.getCriticalPoint();
                    row(sb, "关键点", "lat " + critical.getLat() + " / lon " + critical.getLon()
                            + " · elapsed " + critical.getElapsedMin() + " min · 最近机场 "
                            + escape(critical.getNearestIcao()) + " " + critical.getNearestDistanceNm() + " NM / "
                            + critical.getNearestTimeMin() + " min");
                }
            }
            sb.append("</tbody></table>");
            if (Boolean.TRUE.equals(etops.getEnabled()) && etops.getAlternates() != null
                    && !etops.getAlternates().isEmpty()) {
                sb.append("<table><thead><tr><th>合格机场</th><th>名称</th><th>距航路 NM</th>")
                        .append("<th>最长跑道 m</th><th>天气可用</th></tr></thead><tbody>");
                for (var alt : etops.getAlternates()) {
                    sb.append("<tr><td>").append(escape(alt.getIcao())).append("</td><td>")
                            .append(escape(alt.getName())).append("</td><td>")
                            .append(alt.getDistanceToRouteNm()).append("</td><td>")
                            .append(alt.getRunwayLengthM()).append("</td><td>")
                            .append(Boolean.TRUE.equals(alt.getWeatherOk()) ? "是" : "否")
                            .append("</td></tr>");
                }
                sb.append("</tbody></table>");
            }
        }

        if (result.getTrajectory() != null && !result.getTrajectory().isEmpty()) {
            sb.append("<h2>4D 航迹（演示级）</h2><table><thead><tr><th>#</th><th>点</th><th>阶段</th>")
                    .append("<th>时间 UTC</th><th>累计 min</th><th>高度 ft</th><th>lat / lon</th></tr></thead><tbody>");
            for (var point : result.getTrajectory()) {
                sb.append("<tr><td>").append(point.getSeq()).append("</td><td>")
                        .append(escape(point.getIdent())).append("</td><td>")
                        .append(point.getPhase() == null ? "" : point.getPhase().getValue()).append("</td><td>")
                        .append(escape(String.valueOf(point.getTimeUtc()))).append("</td><td>")
                        .append(point.getElapsedMin()).append("</td><td>")
                        .append(point.getAltitudeFt()).append("</td><td>")
                        .append(point.getLat()).append(" / ").append(point.getLon())
                        .append("</td></tr>");
            }
            sb.append("</tbody></table>");
        }

        sb.append("<h2>告警</h2><table><thead><tr><th>级别</th><th>代码</th><th>说明</th></tr></thead><tbody>");
        for (Warning warning : result.getWarnings()) {
            String severity = warning.getSeverity() == null ? "INFO" : warning.getSeverity().getValue();
            sb.append("<tr><td class=\"").append(severity.toLowerCase(Locale.ROOT)).append("\">").append(severity)
                    .append("</td><td>").append(escape(warning.getCode()))
                    .append("</td><td>").append(escape(warning.getMessage())).append("</td></tr>");
        }
        sb.append("</tbody></table>");

        if (result.getWeather() != null) {
            sb.append("<h2>气象与 NOTAM 摘要</h2><table><tbody>");
            row(sb, "数据源 / 时效", escape(String.valueOf(result.getWeather().getSource()))
                    + " / generated " + result.getWeather().getGeneratedAt()
                    + " / stale=" + result.getWeather().getStale());
            sb.append("</tbody></table>");
            sb.append("<table><thead><tr><th>站点</th><th>类型</th><th>报文</th><th>来源</th><th>stale</th></tr></thead><tbody>");
            result.getWeather().getStationWeather().stream().limit(20).forEach(wx ->
                    sb.append("<tr><td>").append(escape(wx.getStationIcao())).append("</td><td>")
                            .append(wx.getKind() == null ? "" : wx.getKind().getValue()).append("</td><td>")
                            .append(escape(wx.getRaw())).append("</td><td>").append(escape(wx.getSource()))
                            .append("</td><td>").append(wx.getStale()).append("</td></tr>"));
            sb.append("</tbody></table>");
            sb.append("<table><thead><tr><th>NOTAM</th><th>机场</th><th>内容</th></tr></thead><tbody>");
            result.getWeather().getNotams().stream().limit(20).forEach(notam ->
                    sb.append("<tr><td>").append(escape(notam.getId())).append("</td><td>")
                            .append(escape(notam.getAirportIcao())).append("</td><td>")
                            .append(escape(notam.getText())).append("</td></tr>"));
            sb.append("</tbody></table>");
        }
        sb.append("</body></html>");
        return sb.toString();
    }

    public byte[] renderPdf(OfpDocument doc) {
        CalculationResultView result = doc.result();
        FlightPlanInput input = doc.input();
        List<String> lines = new ArrayList<>();
        lines.add("AEROTALLY COMPUTER FLIGHT PLAN - OPERATIONAL FLIGHT PLAN");
        lines.add("DEMO DATA ONLY - NOT FOR DISPATCH OR AIRWORTHINESS USE");
        lines.add("");
        lines.add("PLAN " + doc.planNo() + "  VERSION v" + doc.version() + "  STATUS " + doc.status());
        lines.add("ROUTE " + input.getOrigin() + " -> " + input.getDestination()
                + "  ETD " + input.getEtdUtc());
        lines.add("MODE " + input.getRouteMode() + "  ROUTE " + safe(input.getRouteText() == null ? "DCT" : input.getRouteText()));
        lines.add("AIRCRAFT " + input.getAircraftType() + "  REG " + safe(input.getRegistration() == null ? "-" : input.getRegistration())
                + "  PAYLOAD " + input.getPayloadKg() + " KG");
        lines.add("CI " + input.getCostIndex() + "  CRZ ALT " + input.getCruiseAltitudeFt()
                + " FT  FUEL POLICY " + input.getFuelPolicyId() + "  EXTRA " + input.getExtraFuelKg() + " KG");
        lines.add("AIRAC " + (result.getMeta() == null ? "-" : result.getMeta().getNavdataCycle())
                + "  CALCULATED " + (result.getMeta() == null ? "-" : result.getMeta().getCalculatedAt()));
        lines.add("");
        lines.add("SUMMARY");
        lines.add("  DISTANCE " + result.getSummary().getDistanceNm() + " NM");
        lines.add("  FLIGHT TIME " + result.getSummary().getFlightTimeMin() + " MIN  BLOCK TIME "
                + result.getSummary().getBlockTimeMin() + " MIN");
        lines.add("  TAKEOFF FUEL " + result.getSummary().getTakeoffFuelKg() + " KG  TRIP FUEL "
                + result.getSummary().getTripFuelKg() + " KG  LANDING FUEL "
                + result.getSummary().getLandingFuelKg() + " KG");
        FuelBreakdown f = result.getFuel();
        lines.add("");
        lines.add("FUEL BREAKDOWN (KG)");
        lines.add("  TAXI " + f.getTaxiKg() + "  TRIP " + f.getTripKg() + "  CONTINGENCY " + f.getContingencyKg()
                + "  ALTERNATE " + f.getAlternateKg());
        lines.add("  FINAL RESERVE " + f.getFinalReserveKg() + "  EXTRA " + f.getExtraKg()
                + "  TANKERING " + f.getTankeringKg());
        WeightResult w = result.getWeight();
        lines.add("");
        lines.add("WEIGHTS (KG) AND LIMITS");
        lines.add("  DOW " + w.getDowKg() + "  ZFW " + w.getZfwKg() + "  TOW " + w.getTowKg() + "  LW " + w.getLwKg());
        lines.add("  MZFW " + w.getMzfwKg() + "  MLW " + w.getMlwKg() + "  MTOW " + w.getMtowKg());
        lines.add("  LIMITS OK " + w.getLimitsOk() + "  LIMITING "
                + (w.getLimitingFactor() == null ? "-" : w.getLimitingFactor().getValue())
                + "  MAX PAYLOAD " + w.getMaxPayloadKg() + " KG  CG " + w.getCgStatus());
        lines.add("  RUNWAYS " + w.getTakeoffRunway() + " / " + w.getLandingRunway()
                + "  REQUIRED " + w.getRequiredRunwayLengthM() + " M");
        lines.add("");
        lines.add("LEGS");
        lines.add("  SEQ FROM  TO    AIRWAY  DIST_NM  TC_DEG  WIND      GS_KT  TIME_MIN  FUEL_KG  ALT_FT");
        for (LegResult leg : result.getLegs()) {
            lines.add(String.format(Locale.ROOT, "  %3d %-5s %-5s %-7s %7s %7s %03d/%02d  %6s %8s %8d %6d",
                    leg.getSeq(), leg.getFrom(), leg.getTo(), leg.getAirway() == null ? "DCT" : leg.getAirway(),
                    leg.getDistanceNm(), leg.getTrueCourseDeg(), leg.getWindDirDeg(), leg.getWindKt(),
                    leg.getGroundSpeedKt(), leg.getTimeMin(), leg.getFuelKg(), leg.getAltitudeFt()));
        }
        lines.add("");
        lines.add("ALTERNATES");
        if (result.getAlternates().isEmpty()) {
            lines.add("  NONE");
        }
        for (AlternateResult alt : result.getAlternates()) {
            lines.add("  #" + alt.getRank() + " " + alt.getIcao() + "  DIST " + alt.getDistanceNm()
                    + " NM  WX_OK " + alt.getWeatherOk() + "  SCORE " + alt.getScore());
        }
        if (result.getEtops() != null) {
            var etops = result.getEtops();
            lines.add("");
            lines.add("ETOPS (DEMO)");
            if (!Boolean.TRUE.equals(etops.getEnabled())) {
                lines.add("  DISABLED");
            } else {
                lines.add("  RULE " + etops.getRuleTimeMin() + " MIN  DIVERSION SPEED "
                        + etops.getDiversionSpeedKt() + " KT  RADIUS " + etops.getRadiusNm() + " NM");
                lines.add("  MAX " + (etops.getMaxDiversionDistanceNm() == null ? "-" : etops.getMaxDiversionDistanceNm())
                        + " NM / " + (etops.getMaxDiversionTimeMin() == null ? "-" : etops.getMaxDiversionTimeMin())
                        + " MIN  WITHIN_LIMIT " + etops.getWithinLimit() + "  SUITABLE "
                        + etops.getSuitableAirportCount());
                if (etops.getCriticalPoint() != null) {
                    var critical = etops.getCriticalPoint();
                    lines.add("  CRITICAL LAT " + critical.getLat() + " LON " + critical.getLon()
                            + " ELAPSED " + critical.getElapsedMin() + " MIN  NEAREST "
                            + critical.getNearestIcao() + " " + critical.getNearestDistanceNm()
                            + " NM / " + critical.getNearestTimeMin() + " MIN");
                }
                if (etops.getAlternates() != null) {
                    for (var alt : etops.getAlternates()) {
                        lines.add("  ETOPS_ALT " + alt.getIcao() + "  ROUTE_DIST " + alt.getDistanceToRouteNm()
                                + " NM  RWY " + alt.getRunwayLengthM() + " M  WX_OK " + alt.getWeatherOk());
                    }
                }
            }
        }
        if (result.getTrajectory() != null && !result.getTrajectory().isEmpty()) {
            lines.add("");
            lines.add("4D TRAJECTORY (DEMO - SIMPLIFIED PROFILE)");
            lines.add("  SEQ IDENT PHASE      TIME_UTC          ELAPSED_MIN  ALT_FT  LAT      LON");
            for (var point : result.getTrajectory()) {
                lines.add(String.format(Locale.ROOT, "  %3d %-5s %-10s %-17s %11s %7d  %8s %9s",
                        point.getSeq(), point.getIdent(),
                        point.getPhase() == null ? "-" : point.getPhase().getValue(),
                        point.getTimeUtc() == null ? "-" : point.getTimeUtc().toInstant(),
                        point.getElapsedMin(), point.getAltitudeFt(), point.getLat(), point.getLon()));
            }
        }
        lines.add("");
        lines.add("WARNINGS");
        for (Warning warning : result.getWarnings()) {
            lines.add("  [" + (warning.getSeverity() == null ? "INFO" : warning.getSeverity().getValue()) + "] "
                    + warning.getCode() + " - " + safe(warning.getMessage()));
        }
        return buildPdf(lines);
    }

    private static byte[] buildPdf(List<String> rawLines) {
        List<List<String>> pages = new ArrayList<>();
        List<String> current = new ArrayList<>();
        for (String raw : rawLines) {
            String line = sanitizeAscii(raw);
            while (line.length() > 100) {
                current.add(line.substring(0, 100));
                line = line.substring(100);
            }
            current.add(line);
            if (current.size() >= 58) {
                pages.add(current);
                current = new ArrayList<>();
            }
        }
        if (!current.isEmpty() || pages.isEmpty()) {
            pages.add(current);
        }

        List<byte[]> objects = new ArrayList<>();
        // object indexes: 1 Catalog, 2 Pages, 3 Font, then (page, content) pairs
        int pageCount = pages.size();
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < pageCount; i++) {
            kids.append(4 + i * 2).append(" 0 R ");
        }
        objects.add(ascii("<< /Type /Catalog /Pages 2 0 R >>"));
        objects.add(ascii("<< /Type /Pages /Kids [" + kids.toString().trim() + "] /Count " + pageCount + " >>"));
        objects.add(ascii("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>"));

        for (int i = 0; i < pageCount; i++) {
            int contentObj = 5 + i * 2;
            objects.add(ascii("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] "
                    + "/Resources << /Font << /F1 3 0 R >> >> /Contents " + contentObj + " 0 R >>"));
            StringBuilder stream = new StringBuilder();
            stream.append("BT\n/F1 8.5 Tf\n12 TL\n40 800 Td\n");
            for (String line : pages.get(i)) {
                stream.append('(').append(escapePdf(line)).append(") Tj\nT*\n");
            }
            stream.append("ET\n");
            byte[] content = ascii(stream.toString());
            String obj = "<< /Length " + content.length + " >>\nstream\n" + stream + "endstream";
            objects.add(ascii(obj));
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        write(out, "%PDF-1.4\n");
        List<Integer> offsets = new ArrayList<>();
        for (int i = 0; i < objects.size(); i++) {
            offsets.add(out.size());
            write(out, (i + 1) + " 0 obj\n");
            out.writeBytes(objects.get(i));
            write(out, "\nendobj\n");
        }
        int xrefOffset = out.size();
        StringBuilder xref = new StringBuilder();
        xref.append("xref\n0 ").append(objects.size() + 1).append("\n");
        xref.append("0000000000 65535 f \n");
        for (Integer offset : offsets) {
            xref.append(String.format(Locale.ROOT, "%010d 00000 n \n", offset));
        }
        xref.append("trailer\n<< /Size ").append(objects.size() + 1).append(" /Root 1 0 R >>\n");
        xref.append("startxref\n").append(xrefOffset).append("\n%%EOF\n");
        write(out, xref.toString());
        return out.toByteArray();
    }

    private static byte[] ascii(String value) {
        return value.getBytes(StandardCharsets.US_ASCII);
    }

    private static void write(ByteArrayOutputStream out, String value) {
        out.writeBytes(ascii(value));
    }

    private static String escapePdf(String value) {
        return value.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)");
    }

    private static String sanitizeAscii(String value) {
        StringBuilder sb = new StringBuilder(value.length());
        for (char c : value.toCharArray()) {
            sb.append(c >= 32 && c <= 126 ? c : '?');
        }
        return sb.toString();
    }

    private static String safe(String value) {
        return value == null ? "-" : value;
    }

    private static void row(StringBuilder sb, String label, String value) {
        sb.append("<tr><th style=\"width:220px\">").append(escape(label)).append("</th><td>").append(value).append("</td></tr>");
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
