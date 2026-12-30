// SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
// SPDX-License-Identifier: Apache-2.0
package io.synexia.chromellm.standalone;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** Offline executable contract. No service, model, browser, or downloaded fixture. */
public final class SignalChoiceContractTestMain {
    private static final String POLICY = """
            {"version":1,"templates":["B","A"],"groups":2,"coverage":500,"maximum":1000,"margin":0}
            """;
    private static int checks;

    private SignalChoiceContractTestMain() { }

    private static String row(String id, long weight, String a, String b) {
        return "{\"origin\":\"" + id + "\",\"weight\":" + weight
                + ",\"loss\":{\"A\":" + a + ",\"B\":" + b + "},\"veto\":false}\n";
    }

    private static Map<String, Object> run(String input, String... args) throws IOException {
        return SignalChoiceMain.evaluate(new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)), args);
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        checks++;
    }

    private static void rejects(String input, String... args) throws IOException {
        try {
            run(input, args);
            throw new AssertionError("accepted invalid input");
        } catch (IOException expected) {
            checks++;
        }
    }

    private static void hold(String input, String reason, String... args) throws IOException {
        var result = run(input, args);
        check("HOLD".equals(result.get("status")) && reason.equals(result.get("reason"))
                && result.get("selected") == null && Boolean.FALSE.equals(result.get("writeAuthorized")), reason);
    }

    public static void main(String[] args) throws Exception {
        String left = row("left", 99, "0", "250");
        String right = row("right", 1, "1000", "250");
        String input = POLICY + left + right;
        var result = run(input);
        check("A".equals(result.get("selected")), "unequal group weights");
        check("100000".equals(result.get("denominator")), "shared denominator");
        check(((Map<?, ?>) result.get("bounds")).get("A").equals(List.of("1000", "1000", "100")), "loss 1/100");
        check(Boolean.FALSE.equals(result.get("writeAuthorized")), "proposal only");
        String digest = (String) result.get("sha256");
        check(result.equals(run(input, "--sha256", digest)), "exact replay");
        hold(input.replace("\n", "\r\n"), "STALE_INPUT", "--sha256", digest);
        var stale = run(input, "--sha256", "0".repeat(64));
        check("0".repeat(64).equals(stale.get("expectedSha256")) && stale.get("sha256").equals(digest)
                && !stale.containsKey("bounds") && !result.containsKey("expectedSha256"), "stale evidence");
        var copied = run(POLICY + left + left + right, "--inspect", "left");
        check(result.get("bounds").equals(copied.get("bounds")), "copy does not vote twice");
        check(copied.get("sourceLines").equals(List.of(2L, 3L)), "source range");
        check(copied.get("occurrences").equals(3L) && copied.get("groups").equals(2L), "keep occurrences");
        check(!digest.equals(copied.get("sha256")), "distinct source ledger");
        check(run(input, "--inspect", "missing").get("sourceLines").equals(List.of()), "no invented source");
        check(run(input.stripTrailing()).get("bounds").equals(result.get("bounds")), "final line without LF");
        check("A".equals(run(POLICY + left + row("right", 1, "null", "null")).get("selected")), "decisive bounds");
        String balanced = POLICY + row("a", 1, "0", "1000") + row("b", 1, "1000", "0");
        hold(balanced, "OVERLAP");
        hold(POLICY + row("a", 1, "0", "1000") + row("b", 1, "null", "null"), "OVERLAP");
        hold(POLICY + row("a", 1, "0", "null") + row("b", 1, "0", "null"), "OVERLAP");
        hold(POLICY + row("a", 1, "null", "null") + row("b", 1, "null", "null"), "COVERAGE");
        hold(input.replace("\"maximum\":1000", "\"maximum\":9"), "DISTANT");
        hold(input.replace("\"margin\":0", "\"margin\":240"), "OVERLAP");
        hold(POLICY + left, "INCOMPLETE_ROSTER");
        hold(POLICY + left + right.replace("false", "true"), "MANDATORY_HOLD");
        check(run(POLICY + left + right.replace("false", "true")).get("firstVetoLine").equals(3L), "late veto");
        check("A".equals(run(POLICY + row("a", Long.MAX_VALUE, "0", "1000")
                + row("b", Long.MAX_VALUE - 1, "1000", "0")).get("selected")), "one unit at high weight");
        rejects(POLICY + right + left);
        rejects(POLICY + left + left.replace("99", "98") + right);
        rejects(input.replace("\"B\":250", "\"C\":250"));
        rejects(input.replace("\"B\":250", "\"A\":250"));
        rejects(input.replace("\"B\":250", "\"B\":1001"));
        for (String encoded : List.of("250.0", "250e0", "25e1", "2.5e2")) {
            check(run(input.replace("\"B\":250", "\"B\":" + encoded)).get("bounds").equals(result.get("bounds")),
                    "exact integer representation");
        }
        rejects(input.replace("\"B\":250", "\"B\":0.9"));
        rejects(input.replace("\"B\":250", "\"B\":1e999999"));
        rejects(input.replace("\"B\":250", "\"B\":true"));
        rejects(input.replace("\"B\",\"A\"", "\"A\",\"A\""));
        rejects(input.replace("\"weight\":99", "\"weight\":0"));
        rejects(input.replace("\"weight\":99", "\"weight\":9223372036854775808"));
        rejects(input.replace("\"veto\":false", "\"veto\":null"));
        rejects(input + " ".repeat(65537));
        rejects(input + "{");
        rejects(input, "--sha256", "invalid");
        rejects(input, "--inspect", "a", "--inspect", "b");
        rejects(input, "--backend", "cli");
        rejects("");
        System.out.println("Signal choice contract checks passed: " + checks);
    }
}
