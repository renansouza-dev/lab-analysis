package com.renansouza.api.pdfservice;

import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Simulation;
import io.gatling.javaapi.http.HttpProtocolBuilder;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

import static io.gatling.javaapi.core.CoreDsl.atOnceUsers;
import static io.gatling.javaapi.core.CoreDsl.constantUsersPerSec;
import static io.gatling.javaapi.core.CoreDsl.rampUsersPerSec;
import static io.gatling.javaapi.core.CoreDsl.scenario;
import static io.gatling.javaapi.core.CoreDsl.slo;
import static io.gatling.javaapi.core.CoreDsl.stressPeakUsers;
import static io.gatling.javaapi.http.HttpDsl.ByteArrayBodyPart;
import static io.gatling.javaapi.http.HttpDsl.http;
import static io.gatling.javaapi.http.HttpDsl.status;

public class UploadDocumentSimulation extends Simulation {

    static final int MAX_BYTES = 10 * 1024 * 1024;
    static final int MIN_VALID_BYTES = 128;
    static final double INVALID_RATIO = Double.parseDouble(System.getProperty("invalidRatio", "0.05"));

    static final int WARMUP_FROM = 1, WARMUP_TO = 10, WARMUP_SECS = 60;
    static final int STEADY_RATE = 10, STEADY_SECS = 120;
    static final int SPIKE_USERS = 300, SPIKE_SECS = 30;
    static final int COOL_RATE = 5, COOL_SECS = 60;

    static final int TOTAL_USERS =
            (WARMUP_FROM + WARMUP_TO) * WARMUP_SECS / 2
                    + STEADY_RATE * STEADY_SECS
                    + SPIKE_USERS
                    + COOL_RATE * COOL_SECS;

    enum Kind {
        VALID(202), EMPTY(400), OVERSIZE(413), DUPLICATE(409);
        final int expectedStatus;

        Kind(int s) {
            this.expectedStatus = s;
        }
    }

    static final byte[] DUPLICATE_PDF = build(Kind.VALID, 2048, -1);

    static byte[] build(Kind kind, int size, int seq) {
        if (kind == Kind.EMPTY) return new byte[0];
        if (kind == Kind.DUPLICATE) return DUPLICATE_PDF;

        byte[] pdf = new byte[size];
        byte[] head = ("%PDF-1.7\n% " + UUID.randomUUID() + "-" + seq + "\n").getBytes(StandardCharsets.US_ASCII);
        byte[] tail = "\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(head, 0, pdf, 0, Math.min(head.length, size));
        System.arraycopy(tail, 0, pdf, Math.max(head.length, size - tail.length), Math.min(tail.length, size - head.length));
        return pdf;
    }

    static int sizeFor(Kind kind) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        return switch (kind) {
            case VALID -> {
                double ln = Math.log(MIN_VALID_BYTES) + r.nextDouble() * (Math.log(MAX_BYTES) - Math.log(MIN_VALID_BYTES));
                yield (int) Math.min(MAX_BYTES, Math.exp(ln));
            }
            case OVERSIZE -> MAX_BYTES + 1024 + r.nextInt(2 * 1024 * 1024);
            default -> 0;
        };
    }

    static Iterator<Map<String, Object>> feeder(int total) {
        int invalid = (int) Math.round(total * INVALID_RATIO);
        Kind[] bad = {Kind.EMPTY, Kind.OVERSIZE, Kind.DUPLICATE};

        List<Kind> kinds = new ArrayList<>(total);
        for (int i = 0; i < invalid; i++) kinds.add(bad[i % bad.length]);
        while (kinds.size() < total) kinds.add(Kind.VALID);
        Collections.shuffle(kinds, new Random(42));

        AtomicInteger idx = new AtomicInteger();
        return new Iterator<>() {
            public boolean hasNext() {
                return true;
            }

            public Map<String, Object> next() {
                int i = idx.getAndIncrement();
                Kind k = i < kinds.size() ? kinds.get(i) : Kind.VALID;
                return Map.of("kind", k.name(), "seq", i, "size", sizeFor(k));
            }
        };
    }

    HttpProtocolBuilder protocol = http.baseUrl(System.getProperty("baseUrl", "http://localhost:8080"));

    ScenarioBuilder seed = scenario("Upload document seed duplicate")
            .exec(http("seed-duplicate")
                    .post("/v1/documents")
                    .bodyPart(ByteArrayBodyPart("file", DUPLICATE_PDF)
                            .fileName("dup.pdf").contentType("application/pdf"))
                    .check(status().in(202, 409)));

    ScenarioBuilder upload = scenario("Upload PDF")
            .feed(feeder(TOTAL_USERS))
            .exec(http(s -> "upload-" + s.getString("kind"))
                    .post("/v1/documents")
                    .bodyPart(
                            ByteArrayBodyPart("file", s -> {
                                        Kind k = Kind.valueOf(s.getString("kind"));
                                        return build(k, s.getInt("size"), s.getInt("seq"));
                                    }
                            )
                                    .fileName("document.pdf").contentType("application/pdf"))
                    .check(status().is(s -> Kind.valueOf(s.getString("kind")).expectedStatus)));

    {
        setUp(
                seed.injectOpen(atOnceUsers(1)).protocols(protocol)
                        .andThen(upload.injectOpen(
                                rampUsersPerSec(WARMUP_FROM).to(WARMUP_TO).during(WARMUP_SECS),
                                constantUsersPerSec(STEADY_RATE).during(STEADY_SECS),
                                stressPeakUsers(SPIKE_USERS).during(SPIKE_SECS),
                                constantUsersPerSec(COOL_RATE).during(COOL_SECS)
                        ).protocols(protocol))
        ).slos(
                slo.requests().errorRatio().lt(0.01),
                slo.requests().responseTime().percentile(95).lt(3000)
        );
    }

}
