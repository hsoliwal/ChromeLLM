// SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
// SPDX-License-Identifier: Apache-2.0
package io.synexia.chromellm.standalone;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** End-to-end from local snapshots to the existing measured-signal interface. */
public final class TextSignalContractTestMain {
    private static final String A = "build=BUILD FAILURE";
    private static final String B = "docs=broken link";
    private static int checks;

    private TextSignalContractTestMain() { }

    private static void require(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private static Map<?, ?> run(String... args) throws Exception {
        return (Map<?, ?>) McpJson.parse(new String(TextSignalMain.run(args), StandardCharsets.UTF_8));
    }

    private static void reject(String... args) throws Exception {
        try {
            TextSignalMain.run(args);
            throw new AssertionError("invalid input accepted");
        } catch (IOException expected) {
            checks++;
        }
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("signals ");
        try {
            checkFiles(dir);
        } finally {
            try (var files = Files.list(dir)) {
                for (Path file : files.toList()) Files.delete(file);
            }
            Files.delete(dir);
        }
        System.out.println("Text signal checks passed: " + checks);
    }

    private static void checkFiles(Path dir) throws Exception {
        String a = Files.writeString(dir.resolve("first copy"), "private marker\r\nBUILD FAILURE\nBUILD FAILURE").toString();
        String copy = Files.copy(Path.of(a), dir.resolve("second")).toString();
        String b = Files.writeString(dir.resolve("third"), "broken link").toString();
        String c = Files.writeString(dir.resolve("fourth"), "one\rBUILD FAILURE").toString();
        String blank = Files.writeString(dir.resolve("empty"), "").toString();
        String mixed = Files.writeString(dir.resolve("mixed"), "BUILD FAILURE\nbroken link\nBLOCK").toString();
        var one = run(A, B, "--", a);
        require("build".equals(one.get("selected")), "singleton");
        require(Boolean.FALSE.equals(one.get("writeAuthorized")), "never execute");
        require(!one.toString().contains("private marker") && !one.toString().contains(a), "no excerpt or path");
        var first = (Map<?, ?>) ((List<?>) one.get("sources")).getFirst();
        require(((Map<?, ?>) first.get("firstLines")).get("build").toString().equals("2"), "CRLF");
        var copies = run(A, B, "--", a, copy, b);
        require("HOLD".equals(copies.get("status")), "copies and repetitions cannot win");
        require("2".equals(copies.get("groups").toString()) && "3".equals(copies.get("occurrences").toString()),
                "copies remain traceable");
        require("COVERAGE".equals(run(A, B, "--", blank).get("reason")), "empty is unknown");
        require("COVERAGE".equals(run(A, B, "--", mixed).get("reason")), "mixed is unknown");
        require("COVERAGE".equals(run(A, B, "--", a, mixed, blank).get("reason")), "retain unknown mass");
        var majority = run(A, B, "--", a, c, mixed);
        require("build".equals(majority.get("selected")), "majority despite unknown");
        var support = (List<?>) ((Map<?, ?>) majority.get("bounds")).get("build");
        require(support.equals(List.of("0", "1000", "2")), "exact loss bounds");
        var veto = run("--veto", "BLOCK", A, B, "--", a, c, mixed);
        require("MANDATORY_HOLD".equals(veto.get("reason")), "last file veto");
        var finalSource = (Map<?, ?>) ((List<?>) veto.get("sources")).getLast();
        require(finalSource.get("vetoLine").toString().equals("3"), "original veto line");
        String sha = (String) majority.get("sha256");
        require("MATCH".equals(run("--sha256", sha, B, A, "--", mixed, c, a).get("reason")), "input order");
        require("STALE_INPUT".equals(run("--sha256", sha, "build=FAILURE", B, "--", a, c, mixed).get("reason")),
                "different query with same matches");
        require("STALE_INPUT".equals(run("--sha256", sha, "--veto", "unused", B, A, "--", c, a, mixed).get("reason")),
                "changed veto policy");
        byte[] ledger = TextSignalMain.run("--ledger", A, B, "--", a, c, mixed);
        require(Arrays.equals(ledger, TextSignalMain.run("--ledger", B, A, "--", c, mixed, a)), "stable ledger");
        var original = SignalChoiceMain.evaluate(new ByteArrayInputStream(ledger), "--sha256", sha);
        require(original.get("selected").equals(majority.get("selected"))
                && original.get("bounds").equals(majority.get("bounds")), "replay through original owner");
        Files.writeString(Path.of(c), "changed\rBUILD FAILURE");
        require("STALE_INPUT".equals(run("--sha256", sha, B, A, "--", c, a, mixed).get("reason")), "changed source");
        String unicode = Files.writeString(dir.resolve("unicode"), "text\r💡.[]\n--veto BLOCK").toString();
        require("idea".equals(run("idea=💡.[]", "other=.+", "--", unicode).get("selected")), "literal Unicode");
        require("COVERAGE".equals(run("idea=💡x[]", "other=.+", "--", unicode).get("reason")), "no regex");
        reject(A, B, "--", a, dir.resolve("missing").toString());
        reject(A, B, "--", a, dir.toString());
        reject(A, B, "--", Files.write(dir.resolve("invalid"), new byte[]{(byte) 0xc3}).toString());
        reject(A, B, "--", Files.write(dir.resolve("zero"), new byte[]{0}).toString());
        reject(A, B, "--", Files.write(dir.resolve("large"), new byte[1048577]).toString());
        reject(A, A, "--", a);
        reject(A, "same=BUILD FAILURE", "--", a);
        reject(A, "other=", "--", a);
        reject(A, B, "--veto", "", "--", a);
        reject(A, B, "--", a, "");
        reject(A, "--", a);
        reject(A, B, "--");
        reject("--ledger", "--sha256", sha, A, B, "--", a);
        reject("--sha256", "bad", A, B, "--", a);
        reject(A, "x=" + "x".repeat(257), "--", a);
        reject(A, B, "--sha256=" + "0".repeat(64), "--", a);
        reject(A, B, "--veto=BLOCK", "--", a, c, mixed);
        reject(A, B, "--veto", "--ledger", "--", a);
    }
}
