package com.aerotally.flightplan.calc;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FlightPlanCalculatorTest {

    private static final Instant ETD = Instant.parse("2026-12-22T08:00:00Z");
    private final FlightPlanCalculator calculator = new FlightPlanCalculator();

    @Test
    void greatCircleCalmWindProducesExpectedSummaryFuelAndWeight() {
        CalculationResult result = calculator.calculate(
                input("ZSPD", "ZBAA", RouteMode.GREAT_CIRCLE, null, null, 12000),
                context("ZSPD", "ZBAA", Map.of(), Map.of(), Map.of(), Map.of(), false, false));

        assertThat(result.summary().distanceNm()).isEqualByComparingTo("60.0");
        assertThat(result.summary().flightTimeMin()).isEqualTo(8);
        assertThat(result.summary().blockTimeMin()).isEqualTo(23);
        assertThat(result.summary().takeoffFuelKg()).isEqualTo(2540);
        assertThat(result.summary().tripFuelKg()).isEqualTo(320);
        assertThat(result.summary().landingFuelKg()).isEqualTo(2000);

        assertThat(result.fuel().taxiKg()).isEqualTo(220);
        assertThat(result.fuel().tripKg()).isEqualTo(320);
        assertThat(result.fuel().contingencyKg()).isEqualTo(200);
        assertThat(result.fuel().alternateKg()).isZero();
        assertThat(result.fuel().finalReserveKg()).isEqualTo(1800);
        assertThat(result.fuel().extraKg()).isZero();
        assertThat(result.fuel().tankeringKg()).isZero();
        assertThat(result.fuel().takeoffFuelKg()).isEqualTo(2540);
        assertThat(result.fuel().landingFuelKg()).isEqualTo(2000);

        assertThat(result.legs()).hasSize(1);
        LegResult leg = result.legs().get(0);
        assertThat(leg.from()).isEqualTo("ZSPD");
        assertThat(leg.to()).isEqualTo("ZBAA");
        assertThat(leg.airway()).isNull();
        assertThat(leg.groundSpeedKt()).isEqualByComparingTo("450.0");
        assertThat(leg.windDirDeg()).isZero();
        assertThat(leg.windKt()).isZero();
        assertThat(leg.timeMin()).isEqualByComparingTo("8.0");
        assertThat(leg.fuelKg()).isEqualTo(320);
        assertThat(leg.trueCourseDeg()).isEqualByComparingTo("0.0");
        assertThat(leg.altitudeFt()).isEqualTo(33000);

        assertThat(result.weight().limitsOk()).isTrue();
        assertThat(result.weight().limitingFactor()).isNull();
        assertThat(result.weight().zfwKg()).isEqualTo(54100);
        assertThat(result.weight().towKg()).isEqualTo(56640);
        assertThat(result.weight().lwKg()).isEqualTo(56320);
        assertThat(result.weight().maxPayloadKg()).isEqualTo(20400);
        assertThat(result.weight().cgPct()).isNull();
        assertThat(result.weight().cgStatus()).isEqualTo("NOT_COMPUTED");

        assertThat(result.warnings()).extracting(Warning::code)
                .containsExactly("DEMO_DATA_NOT_FOR_DISPATCH", "ALTERNATE_NONE");
        assertThat(result.warnings().get(0).severity()).isEqualTo(WarningSeverity.INFO);
    }

    @Test
    void costIndexClampsTrueAirspeedAtTenPercent() {
        CalculationInput highCi = new CalculationInput(
                "ZSPD", "ZBAA", "A320", "standard-jet", ETD, 12000,
                new BigDecimal("500"), 33000, RouteMode.GREAT_CIRCLE, null, null, null, 0);
        CalculationResult high = calculator.calculate(highCi,
                context("ZSPD", "ZBAA", Map.of(), Map.of(), Map.of(), Map.of(), false, false));
        assertThat(high.legs().get(0).groundSpeedKt()).isEqualByComparingTo("495.0");
        assertThat(high.legs().get(0).timeMin()).isEqualByComparingTo("7.3");
        assertThat(high.summary().flightTimeMin()).isEqualTo(7);

        CalculationInput lowCi = new CalculationInput(
                "ZSPD", "ZBAA", "A320", "standard-jet", ETD, 12000,
                new BigDecimal("0"), 33000, RouteMode.GREAT_CIRCLE, null, null, null, 0);
        CalculationResult low = calculator.calculate(lowCi,
                context("ZSPD", "ZBAA", Map.of(), Map.of(), Map.of(), Map.of(), false, false));
        assertThat(low.legs().get(0).groundSpeedKt()).isEqualByComparingTo("436.5");
    }

    @Test
    void headwindReducesGroundSpeedAndIncreasesTimeAndFuel() {
        Map<String, Wind> winds = Map.of("ZSPD", new Wind(0, 50));
        CalculationResult result = calculator.calculate(
                input("ZSPD", "ZBAA", RouteMode.GREAT_CIRCLE, null, null, 12000),
                context("ZSPD", "ZBAA", Map.of(), Map.of(), Map.of(), winds, false, false));

        LegResult leg = result.legs().get(0);
        assertThat(leg.groundSpeedKt()).isEqualByComparingTo("400.0");
        assertThat(leg.windDirDeg()).isZero();
        assertThat(leg.windKt()).isEqualTo(50);
        assertThat(leg.timeMin()).isEqualByComparingTo("9.0");
        assertThat(leg.fuelKg()).isEqualTo(360);
        assertThat(result.summary().flightTimeMin()).isEqualTo(9);
        assertThat(result.summary().blockTimeMin()).isEqualTo(24);
        assertThat(result.summary().tripFuelKg()).isEqualTo(360);
        assertThat(result.warnings()).extracting(Warning::code).doesNotContain("WIND_UNREALISTIC");
    }

    @Test
    void unrealisticWindFallsBackToCalmAndAddsWarning() {
        for (Wind badWind : List.of(new Wind(0, 440), new Wind(90, 500))) {
            CalculationResult result = calculator.calculate(
                    input("ZSPD", "ZBAA", RouteMode.GREAT_CIRCLE, null, null, 12000),
                    context("ZSPD", "ZBAA", Map.of(), Map.of(), Map.of(),
                            Map.of("ZSPD", badWind), false, false));

            LegResult leg = result.legs().get(0);
            assertThat(leg.groundSpeedKt()).isEqualByComparingTo("450.0");
            assertThat(leg.windDirDeg()).isZero();
            assertThat(leg.windKt()).isZero();
            assertThat(result.warnings()).extracting(Warning::code).contains("WIND_UNREALISTIC");
            assertThat(result.summary().tripFuelKg()).isEqualTo(320);
        }
    }

    @Test
    void airwayRouteUsesSegmentDistanceAndReturnsTwoLegs() {
        Airport origin = airport("ZSPD", 0, 0, new Runway("18L", 3800));
        Airport destination = airport("ZBAA", 1, 1, new Runway("18L", 3800));
        // Origin -> PUD uses the airway segment distance 90.00 NM; PUD -> ZBAA is a direct great-circle leg.
        Map<String, RoutePoint> points = Map.of("PUD", new RoutePoint("PUD", coordinates(0, 1)));
        Map<String, Airway> airways = Map.of("A593", new Airway("A593", List.of(
                new AirwaySegment("ZSPD", "PUD", new BigDecimal("90.00")))));
        CalculationContext ctx = new CalculationContext(
                origin, destination,
                Map.of("ZSPD", origin, "ZBAA", destination),
                points, airways, a320(), standardPolicy(), Map.of(), Map.of(), false, false);

        CalculationResult result = calculator.calculate(
                input("ZSPD", "ZBAA", RouteMode.AIRWAY, "ZSPD A593 PUD ZBAA", null, 12000),
                ctx);

        assertThat(result.legs()).hasSize(2);
        assertThat(result.legs().get(0).from()).isEqualTo("ZSPD");
        assertThat(result.legs().get(0).to()).isEqualTo("PUD");
        assertThat(result.legs().get(0).airway()).isEqualTo("A593");
        assertThat(result.legs().get(0).distanceNm()).isEqualByComparingTo("90.0");
        assertThat(result.legs().get(1).from()).isEqualTo("PUD");
        assertThat(result.legs().get(1).to()).isEqualTo("ZBAA");
        assertThat(result.legs().get(1).airway()).isNull();
        assertThat(result.legs().get(1).distanceNm()).isEqualByComparingTo("60.0");
        assertThat(result.summary().distanceNm()).isEqualByComparingTo("150.0");
        assertThat(result.warnings()).extracting(Warning::code).doesNotContain("ROUTE_SEGMENT_DIRECT");
    }

    @Test
    void missingAirwaySegmentFallsBackToGreatCircleWithWarning() {
        CalculationContext ctx = context("ZSPD", "ZBAA",
                Map.of("PUD", new RoutePoint("PUD", coordinates(0, 1))),
                Map.of(), Map.of(), Map.of(), false, false);

        CalculationResult result = calculator.calculate(
                input("ZSPD", "ZBAA", RouteMode.AIRWAY, "ZSPD B12 PUD ZBAA", null, 12000), ctx);

        assertThat(result.legs()).hasSize(2);
        assertThat(result.legs().get(0).distanceNm()).isEqualByComparingTo("60.0");
        assertThat(result.warnings()).extracting(Warning::code).contains("ROUTE_SEGMENT_DIRECT");
    }

    @Test
    void routeGrammarRejectsUnknownTokensAndConsecutiveAirways() {
        CalculationContext ctx = context("ZSPD", "ZBAA",
                Map.of("PUD", new RoutePoint("PUD", coordinates(0, 1))),
                Map.of(), Map.of(), Map.of(), false, false);

        assertThatThrownBy(() -> calculator.calculate(
                input("ZSPD", "ZBAA", RouteMode.AIRWAY, "ZSPD A593 NOPE ZBAA", null, 12000), ctx))
                .isInstanceOf(CalculationValidationException.class)
                .extracting("field").isEqualTo("routeText");
        assertThatThrownBy(() -> calculator.calculate(
                input("ZSPD", "ZBAA", RouteMode.AIRWAY, "ZSPD A593 B12 PUD ZBAA", null, 12000), ctx))
                .isInstanceOf(CalculationValidationException.class)
                .extracting("field").isEqualTo("routeText");
        assertThatThrownBy(() -> calculator.calculate(
                input("ZSPD", "ZBAA", RouteMode.AIRWAY, "ZBAA PUD ZSPD", null, 12000), ctx))
                .isInstanceOf(CalculationValidationException.class)
                .extracting("field").isEqualTo("routeText");
        assertThatThrownBy(() -> calculator.calculate(
                input("ZSPD", "ZBAA", RouteMode.AIRWAY, "  ", null, 12000), ctx))
                .isInstanceOf(CalculationValidationException.class)
                .extracting("field").isEqualTo("routeText");
    }

    @Test
    void alternateSelectionScoresRadiusRunwayAndWeatherAndReturnsTopThree() {
        Airport origin = airport("ZSPD", -2, 0, new Runway("18L", 3800));
        Airport destination = airport("ZBAA", 0, 0, new Runway("18L", 3800));
        Map<String, Airport> airports = Map.of(
                "ZSPD", origin,
                "ZBAA", destination,
                "ALT1", airport("ALT1", 0.5, 0, new Runway("18L", 3000)),
                "ALT2", airport("ALT2", 1.0, 0, new Runway("18L", 3000)),
                "ALT3", airport("ALT3", 1.5, 0, new Runway("18L", 3000)),
                "ALT4", airport("ALT4", 2.0, 0, new Runway("18L", 3000)),
                "ALT5", airport("ALT5", 2.5, 0, new Runway("18L", 3000)),
                "ALT6", airport("ALT6", 3.0, 0, new Runway("18L", 3000)),
                "ALT7", airport("ALT7", 0.2, 0, new Runway("18L", 1000)),
                "ALT8", airport("ALT8", 4.0, 0, new Runway("18L", 3000)));
        Map<String, Boolean> weatherOk = Map.of(
                "ALT1", true, "ALT2", false, "ALT3", true, "ALT4", true,
                "ALT5", true, "ALT6", true, "ALT7", true, "ALT8", true);
        CalculationContext ctx = new CalculationContext(
                origin, destination, airports, Map.of(), Map.of(), a320(), standardPolicy(),
                Map.of(), weatherOk, false, false);

        CalculationResult result = calculator.calculate(
                input("ZSPD", "ZBAA", RouteMode.GREAT_CIRCLE, null, null, 12000), ctx);

        assertThat(result.alternates()).hasSize(3);
        assertThat(result.alternates()).extracting(AlternateResult::icao)
                .containsExactly("ALT1", "ALT3", "ALT4");
        assertThat(result.alternates().get(0).score()).isEqualByComparingTo("0.8949");
        assertThat(result.alternates().get(1).score()).isEqualByComparingTo("0.6848");
        assertThat(result.alternates().get(2).score()).isEqualByComparingTo("0.5797");
        assertThat(result.alternates().get(0).rank()).isEqualTo(1);
        assertThat(result.alternates().get(0).distanceNm()).isEqualByComparingTo("30.0");
        // Default selection is rank 1: 2400 * 30.02 / 450 = 160.1 -> 160 kg.
        assertThat(result.fuel().alternateKg()).isEqualTo(160);
        assertThat(result.warnings()).extracting(Warning::code).doesNotContain("ALTERNATE_NONE");
    }

    @Test
    void specifiedAlternateMustBeAValidCandidateAndIsUsedForAlternateFuel() {
        Airport origin = airport("ZSPD", -2, 0, new Runway("18L", 3800));
        Airport destination = airport("ZBAA", 0, 0, new Runway("18L", 3800));
        Map<String, Airport> airports = Map.of(
                "ZSPD", origin,
                "ZBAA", destination,
                "ALT1", airport("ALT1", 0.5, 0, new Runway("18L", 3000)),
                "ALT3", airport("ALT3", 1.5, 0, new Runway("18L", 3000)),
                "ALT4", airport("ALT4", 2.0, 0, new Runway("18L", 3000)),
                "ALT7", airport("ALT7", 0.2, 0, new Runway("18L", 1000)));
        Map<String, Boolean> weatherOk = Map.of("ALT1", true, "ALT3", true, "ALT4", true, "ALT7", true);
        CalculationContext ctx = new CalculationContext(
                origin, destination, airports, Map.of(), Map.of(), a320(), standardPolicy(),
                Map.of(), weatherOk, false, false);

        CalculationResult result = calculator.calculate(
                input("ZSPD", "ZBAA", RouteMode.GREAT_CIRCLE, null, "ALT4", 12000), ctx);
        // 2400 * 120.08 / 450 = 640.4 -> 640 kg.
        assertThat(result.fuel().alternateKg()).isEqualTo(640);

        assertThatThrownBy(() -> calculator.calculate(
                input("ZSPD", "ZBAA", RouteMode.GREAT_CIRCLE, null, "ALT7", 12000), ctx))
                .isInstanceOf(CalculationValidationException.class)
                .extracting("field").isEqualTo("alternateIcao");
    }

    @Test
    void weightLimitPriorityAndMaxPayloadBackCalculation() {
        CalculationResult zfwOver = calculator.calculate(
                input("ZSPD", "ZBAA", RouteMode.GREAT_CIRCLE, null, null, 25000),
                context("ZSPD", "ZBAA", Map.of(), Map.of(), Map.of(), Map.of(), false, false));
        assertThat(zfwOver.weight().limitsOk()).isFalse();
        assertThat(zfwOver.weight().limitingFactor()).isEqualTo("ZFW");
        assertThat(zfwOver.weight().maxPayloadKg()).isEqualTo(20400);
        assertThat(zfwOver.warnings()).filteredOn(w -> w.code().equals("WEIGHT_LIMIT_EXCEEDED"))
                .singleElement()
                .extracting(Warning::severity).isEqualTo(WarningSeverity.ERROR);

        FuelPolicy heavyTaxi = new FuelPolicy("standard-jet", new BigDecimal("5"), 45,
                new BigDecimal("2400"), new BigDecimal("25000"), 15);
        CalculationContext mtowContext = new CalculationContext(
                airport("ZSPD", 0, 0, new Runway("18L", 3800)),
                airport("ZBAA", 1, 0, new Runway("18L", 3800)),
                Map.of("ZSPD", airport("ZSPD", 0, 0, new Runway("18L", 3800)),
                        "ZBAA", airport("ZBAA", 1, 0, new Runway("18L", 3800))),
                Map.of(), Map.of(), a320(), heavyTaxi, Map.of(), Map.of(), false, false);
        CalculationResult mtowOver = calculator.calculate(
                input("ZSPD", "ZBAA", RouteMode.GREAT_CIRCLE, null, null, 12000), mtowContext);
        assertThat(mtowOver.weight().towKg()).isEqualTo(81420);
        assertThat(mtowOver.weight().limitingFactor()).isEqualTo("MTOW");
        assertThat(mtowOver.weight().maxPayloadKg()).isEqualTo(8580);

        CalculationContext shortRunwayContext = new CalculationContext(
                airport("ZSPD", 0, 0, new Runway("18L", 1000)),
                airport("ZBAA", 1, 0, new Runway("18L", 3800)),
                Map.of("ZSPD", airport("ZSPD", 0, 0, new Runway("18L", 1000)),
                        "ZBAA", airport("ZBAA", 1, 0, new Runway("18L", 3800))),
                Map.of(), Map.of(), a320(), standardPolicy(), Map.of(), Map.of(), false, false);
        CalculationResult runwayOver = calculator.calculate(
                input("ZSPD", "ZBAA", RouteMode.GREAT_CIRCLE, null, null, 12000), shortRunwayContext);
        assertThat(runwayOver.weight().limitingFactor()).isEqualTo("RUNWAY");
        assertThat(runwayOver.weight().maxPayloadKg()).isZero();
        assertThat(runwayOver.weight().takeoffRunwayLengthM()).isEqualTo(1000);
    }

    @Test
    void longestRunwayTieBreaksBySmallestDesignator() {
        Airport airport = new Airport("TEST", "Test", coordinates(0, 0), List.of(
                new Runway("09R", 3000), new Runway("09L", 3000), new Runway("09C", 2500)));
        Runway selected = FlightPlanCalculator.longestRunway(airport);
        assertThat(selected.designator()).isEqualTo("09L");
    }

    @Test
    void trajectoryFollowsEtdAndLegTimesWithSimplifiedAltitudeProfile() {
        CalculationResult result = calculator.calculate(
                input("ZSPD", "ZBAA", RouteMode.GREAT_CIRCLE, null, null, 12000),
                context("ZSPD", "ZBAA", Map.of(), Map.of(), Map.of(), Map.of(), false, false));

        assertThat(result.trajectory()).hasSize(2);
        TrajectoryPoint origin = result.trajectory().get(0);
        assertThat(origin.seq()).isEqualTo(1);
        assertThat(origin.ident()).isEqualTo("ZSPD");
        assertThat(origin.lat()).isEqualByComparingTo("0");
        assertThat(origin.lon()).isEqualByComparingTo("0");
        assertThat(origin.timeUtc()).isEqualTo(ETD);
        assertThat(origin.elapsedMin()).isEqualByComparingTo("0.0");
        assertThat(origin.altitudeFt()).isZero();
        assertThat(origin.phase()).isEqualTo(TrajectoryPoint.Phase.ORIGIN);

        TrajectoryPoint destination = result.trajectory().get(1);
        assertThat(destination.seq()).isEqualTo(2);
        assertThat(destination.ident()).isEqualTo("ZBAA");
        assertThat(destination.lat()).isEqualByComparingTo("1");
        assertThat(destination.lon()).isEqualByComparingTo("0");
        assertThat(destination.timeUtc()).isEqualTo(ETD.plusSeconds(8 * 60));
        assertThat(destination.elapsedMin()).isEqualByComparingTo("8.0");
        assertThat(destination.altitudeFt()).isZero();
        assertThat(destination.phase()).isEqualTo(TrajectoryPoint.Phase.DESTINATION);
    }

    @Test
    void trajectoryIncludesEnrouteWaypointsAtCruiseAltitude() {
        Airport origin = airport("ZSPD", 0, 0, new Runway("18L", 3800));
        Airport destination = airport("ZBAA", 1, 1, new Runway("18L", 3800));
        Map<String, RoutePoint> points = Map.of("PUD", new RoutePoint("PUD", coordinates(0, 1)));
        Map<String, Airway> airways = Map.of("A593", new Airway("A593", List.of(
                new AirwaySegment("ZSPD", "PUD", new BigDecimal("90.00")))));
        CalculationContext ctx = new CalculationContext(
                origin, destination,
                Map.of("ZSPD", origin, "ZBAA", destination),
                points, airways, a320(), standardPolicy(), Map.of(), Map.of(), false, false);

        CalculationResult result = calculator.calculate(
                input("ZSPD", "ZBAA", RouteMode.AIRWAY, "ZSPD A593 PUD ZBAA", null, 12000), ctx);

        assertThat(result.trajectory()).hasSize(3);
        TrajectoryPoint enroute = result.trajectory().get(1);
        assertThat(enroute.seq()).isEqualTo(2);
        assertThat(enroute.ident()).isEqualTo("PUD");
        assertThat(enroute.lat()).isEqualByComparingTo("0");
        assertThat(enroute.lon()).isEqualByComparingTo("1");
        assertThat(enroute.elapsedMin()).isEqualByComparingTo("12.0");
        assertThat(enroute.timeUtc()).isEqualTo(ETD.plusSeconds(12 * 60));
        assertThat(enroute.altitudeFt()).isEqualTo(33000);
        assertThat(enroute.phase()).isEqualTo(TrajectoryPoint.Phase.ENROUTE);

        TrajectoryPoint destinationPoint = result.trajectory().get(2);
        assertThat(destinationPoint.ident()).isEqualTo("ZBAA");
        assertThat(destinationPoint.elapsedMin()).isEqualByComparingTo("20.0");
        assertThat(destinationPoint.timeUtc()).isEqualTo(ETD.plusSeconds(20 * 60));
        assertThat(destinationPoint.altitudeFt()).isZero();
        assertThat(destinationPoint.phase()).isEqualTo(TrajectoryPoint.Phase.DESTINATION);
    }

    @Test
    void etopsDisabledByDefault() {
        CalculationResult result = calculator.calculate(
                input("ZSPD", "ZBAA", RouteMode.GREAT_CIRCLE, null, null, 12000),
                context("ZSPD", "ZBAA", Map.of(), Map.of(), Map.of(), Map.of(), false, false));

        assertThat(result.etops().enabled()).isFalse();
        assertThat(result.etops().ruleTimeMin()).isZero();
        assertThat(result.etops().diversionSpeedKt()).isEqualByComparingTo("382.5");
        assertThat(result.etops().radiusNm()).isEqualByComparingTo("0.0");
        assertThat(result.etops().withinLimit()).isTrue();
        assertThat(result.etops().suitableAirportCount()).isZero();
        assertThat(result.etops().criticalPoint()).isNull();
        assertThat(result.etops().alternates()).isEmpty();
        assertThat(result.warnings()).extracting(Warning::code).doesNotContain("ETOPS_LIMIT_EXCEEDED");
    }

    @Test
    void etopsWithinLimitReportsCriticalPointAndSuitableAlternates() {
        CalculationResult result = calculator.calculate(
                inputWithEtops("ZSPD", "ZBAA", 60),
                context("ZSPD", "ZBAA", Map.of(), Map.of(), Map.of(), Map.of(), false, false));

        EtopsResult etops = result.etops();
        assertThat(etops.enabled()).isTrue();
        assertThat(etops.ruleTimeMin()).isEqualTo(60);
        assertThat(etops.diversionSpeedKt()).isEqualByComparingTo("382.5");
        assertThat(etops.radiusNm()).isEqualByComparingTo("382.5");
        assertThat(etops.withinLimit()).isTrue();
        assertThat(etops.suitableAirportCount()).isEqualTo(2);
        assertThat(etops.maxDiversionDistanceNm()).isEqualByComparingTo("30.0");
        assertThat(etops.maxDiversionTimeMin()).isEqualByComparingTo("4.7");
        assertThat(etops.criticalPoint()).isNotNull();
        assertThat(etops.criticalPoint().nearestIcao()).isEqualTo("ZBAA");
        assertThat(etops.criticalPoint().nearestDistanceNm()).isEqualByComparingTo("30.0");
        assertThat(etops.criticalPoint().nearestTimeMin()).isEqualByComparingTo("4.7");
        assertThat(etops.criticalPoint().elapsedMin()).isEqualByComparingTo("4.0");
        assertThat(etops.alternates()).extracting(EtopsResult.Alternate::icao)
                .containsExactly("ZBAA", "ZSPD");
        assertThat(etops.alternates().get(0).distanceToRouteNm()).isEqualByComparingTo("0.0");
        assertThat(etops.alternates().get(0).runwayLengthM()).isEqualTo(3800);
        assertThat(result.warnings()).extracting(Warning::code).doesNotContain("ETOPS_LIMIT_EXCEEDED");
    }

    @Test
    void etopsExceedingRuleTimeAddsErrorWarningAndLongerRulePasses() {
        CalculationContext ctx = contextWithCoordinates("ZSPD", 0, 0, "ZBAA", 15, 0);

        CalculationResult exceeded = calculator.calculate(inputWithEtops("ZSPD", "ZBAA", 60), ctx);
        assertThat(exceeded.etops().enabled()).isTrue();
        assertThat(exceeded.etops().withinLimit()).isFalse();
        assertThat(exceeded.etops().maxDiversionTimeMin()).isGreaterThan(new BigDecimal("60.0"));
        assertThat(exceeded.etops().criticalPoint()).isNotNull();
        assertThat(exceeded.warnings()).filteredOn(w -> w.code().equals("ETOPS_LIMIT_EXCEEDED"))
                .singleElement()
                .extracting(Warning::severity).isEqualTo(WarningSeverity.ERROR);

        CalculationResult relaxed = calculator.calculate(inputWithEtops("ZSPD", "ZBAA", 120), ctx);
        assertThat(relaxed.etops().withinLimit()).isTrue();
        assertThat(relaxed.etops().radiusNm()).isEqualByComparingTo("765.0");
        assertThat(relaxed.warnings()).extracting(Warning::code).doesNotContain("ETOPS_LIMIT_EXCEEDED");
    }

    @Test
    void etopsWithoutSuitableAirportsFailsAssessment() {
        Airport origin = airport("ZSPD", 0, 0, new Runway("18L", 1000));
        Airport destination = airport("ZBAA", 1, 0, new Runway("18L", 1000));
        CalculationContext ctx = new CalculationContext(
                origin, destination,
                Map.of("ZSPD", origin, "ZBAA", destination),
                Map.of(), Map.of(), a320(), standardPolicy(), Map.of(), Map.of(), false, false);

        CalculationResult result = calculator.calculate(inputWithEtops("ZSPD", "ZBAA", 60), ctx);

        assertThat(result.etops().enabled()).isTrue();
        assertThat(result.etops().suitableAirportCount()).isZero();
        assertThat(result.etops().withinLimit()).isFalse();
        assertThat(result.etops().maxDiversionDistanceNm()).isNull();
        assertThat(result.etops().maxDiversionTimeMin()).isNull();
        assertThat(result.etops().criticalPoint()).isNull();
        assertThat(result.etops().alternates()).isEmpty();
        assertThat(result.warnings()).filteredOn(w -> w.code().equals("ETOPS_LIMIT_EXCEEDED"))
                .singleElement()
                .extracting(Warning::severity).isEqualTo(WarningSeverity.ERROR);
    }

    @Test
    void validationRejectsInvalidEtopsMinutes() {
        CalculationContext ctx = context("ZSPD", "ZBAA", Map.of(), Map.of(), Map.of(), Map.of(), false, false);
        for (int bad : List.of(30, 59, 371)) {
            CalculationInput badEtops = new CalculationInput(
                    "ZSPD", "ZBAA", "A320", "standard-jet", ETD, 0,
                    new BigDecimal("30"), 33000, RouteMode.GREAT_CIRCLE, null, null, null, 0, bad);
            assertThatThrownBy(() -> calculator.calculate(badEtops, ctx))
                    .isInstanceOf(CalculationValidationException.class)
                    .extracting("field").isEqualTo("etopsMinutes");
        }
    }

    @Test
    void staleWeatherAndUnavailableNotamProduceWarnings() {
        CalculationResult result = calculator.calculate(
                input("ZSPD", "ZBAA", RouteMode.GREAT_CIRCLE, null, null, 12000),
                context("ZSPD", "ZBAA", Map.of(), Map.of(), Map.of(), Map.of(), true, true));
        assertThat(result.warnings()).extracting(Warning::code)
                .contains("WEATHER_STALE", "NOTAM_UNAVAILABLE", "DEMO_DATA_NOT_FOR_DISPATCH");
    }

    @Test
    void validationRejectsInvalidInputs() {
        CalculationContext ctx = context("ZSPD", "ZBAA", Map.of(), Map.of(), Map.of(), Map.of(), false, false);
        CalculationInput sameAirport = new CalculationInput(
                "ZSPD", "ZSPD", "A320", "standard-jet", ETD, 0,
                new BigDecimal("30"), 33000, RouteMode.GREAT_CIRCLE, null, null, null, 0);
        assertThatThrownBy(() -> calculator.calculate(sameAirport, ctx))
                .isInstanceOf(CalculationValidationException.class)
                .extracting("field").isEqualTo("destination");

        CalculationInput badAltitude = new CalculationInput(
                "ZSPD", "ZBAA", "A320", "standard-jet", ETD, 0,
                new BigDecimal("30"), 33500, RouteMode.GREAT_CIRCLE, null, null, null, 0);
        assertThatThrownBy(() -> calculator.calculate(badAltitude, ctx))
                .isInstanceOf(CalculationValidationException.class)
                .extracting("field").isEqualTo("cruiseAltitudeFt");

        CalculationInput badRadius = new CalculationInput(
                "ZSPD", "ZBAA", "A320", "standard-jet", ETD, 0,
                new BigDecimal("30"), 33000, RouteMode.GREAT_CIRCLE, null, null, new BigDecimal("10"), 0);
        assertThatThrownBy(() -> calculator.calculate(badRadius, ctx))
                .isInstanceOf(CalculationValidationException.class)
                .extracting("field").isEqualTo("alternateRadiusNm");
    }

    private CalculationInput input(String origin, String destination, RouteMode mode,
                                   String routeText, String alternateIcao, long payloadKg) {
        return new CalculationInput(origin, destination, "A320", "standard-jet", ETD, payloadKg,
                new BigDecimal("30"), 33000, mode, routeText, alternateIcao, null, 0);
    }

    private CalculationInput inputWithEtops(String origin, String destination, int etopsMinutes) {
        return new CalculationInput(origin, destination, "A320", "standard-jet", ETD, 12000,
                new BigDecimal("30"), 33000, RouteMode.GREAT_CIRCLE, null, null, null, 0, etopsMinutes);
    }

    private CalculationContext contextWithCoordinates(String originIcao, double originLat, double originLon,
                                                      String destinationIcao, double destinationLat,
                                                      double destinationLon) {
        Airport origin = airport(originIcao, originLat, originLon, new Runway("18L", 3800));
        Airport destination = airport(destinationIcao, destinationLat, destinationLon,
                new Runway("18L", 3800));
        return new CalculationContext(
                origin, destination,
                Map.of(originIcao, origin, destinationIcao, destination),
                Map.of(), Map.of(), a320(), standardPolicy(), Map.of(), Map.of(), false, false);
    }

    private CalculationContext context(String originIcao,
                                       String destinationIcao,
                                       Map<String, RoutePoint> routePoints,
                                       Map<String, Airway> airways,
                                       Map<String, Boolean> weatherOk,
                                       Map<String, Wind> winds,
                                       boolean weatherStale,
                                       boolean notamUnavailable) {
        Airport origin = airport(originIcao, 0, 0, new Runway("18L", 3800));
        Airport destination = airport(destinationIcao, 1, 0, new Runway("18L", 3800));
        return new CalculationContext(
                origin, destination,
                Map.of(originIcao, origin, destinationIcao, destination),
                routePoints, airways, a320(), standardPolicy(), winds, weatherOk,
                weatherStale, notamUnavailable);
    }

    private static Airport airport(String icao, double lat, double lon, Runway... runways) {
        return new Airport(icao, icao, coordinates(lat, lon), List.of(runways));
    }

    private static Coordinates coordinates(double lat, double lon) {
        return new Coordinates(BigDecimal.valueOf(lat), BigDecimal.valueOf(lon));
    }

    private static AircraftType a320() {
        return new AircraftType("A320", new BigDecimal("450"), new BigDecimal("2400"),
                78000, 66000, 62500, 42100, 24210, 1800);
    }

    private static FuelPolicy standardPolicy() {
        return new FuelPolicy("standard-jet", new BigDecimal("5"), 45,
                new BigDecimal("2400"), new BigDecimal("220"), 15);
    }
}
