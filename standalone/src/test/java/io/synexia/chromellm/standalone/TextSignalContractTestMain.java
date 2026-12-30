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
            checkRules(dir);
        } finally {
            try (var files = Files.list(dir)) {
                for (Path file : files.toList()) Files.delete(file);
            }
            Files.delete(dir);
        }
        System.out.println("Text signal checks passed: " + checks);
    }

    private static void checkRules(Path dir) throws Exception {
        Path rules = dir.resolve("shared rules.json");
        String source = Files.writeString(dir.resolve("example"), "BUILD FAILURE\nSTOP").toString();
        String path = rules.toString();
        String export = new String(TextSignalMain.run("--export-rules", B, A), StandardCharsets.UTF_8);
        String sample = "{\"rule\":\"unique-literal-majority-v1\",\"pairs\":[[\"build\",\"BUILD FAILURE\"],"
                + "[\"docs\",\"broken link\"]],\"veto\":null}";
        require(export.equals(sample + "\n"), "stable rule exchange");
        Files.writeString(rules, export);
        require(run("--rules", path, "--", source).equals(run(A, B, "--", source)), "shared rules");
        require(Arrays.equals(TextSignalMain.run("--ledger", "--rules", path, "--", source),
                TextSignalMain.run("--ledger", B, A, "--", source)), "same ledger");
        String sha = (String) run(A, B, "--", source).get("sha256");
        require(run("--rules", path, "--sha256", sha, "--", source).equals(run(A, B, "--", source)),
                "successful replay remains identical");
        Files.write(rules, TextSignalMain.run("--export-rules", "--veto", "STOP", A, B));
        var veto = run("--rules", path, "--", source);
        require("MANDATORY_HOLD".equals(veto.get("reason")), "saved veto");
        var stale = run("--sha256", sha, "--rules", path, "--", source);
        require("STALE_INPUT".equals(stale.get("reason")) && sha.equals(stale.get("expectedSha256"))
                && !sha.equals(stale.get("sha256")) && stale.get("selected") == null, "stale veto receipt");
        require(!veto.toString().contains("STOP") && !veto.toString().contains(path), "redacted report");
        String special = "2=💡:\"=\\🔎";
        Files.write(rules, TextSignalMain.run("--export-rules", "10=ten", special, "__proto__=STOP"));
        require(run("--rules", path, "--", source).equals(run("10=ten", special, "__proto__=STOP", "--", source)),
                "numeric and special IDs");
        reject("--rules", path, A, "--", source);
        reject(A, "--rules", path, "--", source);
        reject("--rules", path, "--veto", "STOP", "--", source);
        reject("--veto", "STOP", "--rules", path, "--", source);
        reject("--rules", path, "--rules", path, "--", source);
        reject("--ledger", "--sha256", sha, "--rules", path, "--", source);
        reject("--rules", path, "--");
        reject("--rules", dir.toString(), "--", source);
        reject("--rules", dir.resolve("missing").toString(), "--", source);
        reject("--export-rules", A, B, "--", source);
        reject("--export-rules", "--ledger", A, B);
        reject("--export-rules", "--sha256", sha, A, B);
        reject("--export-rules", "--rules", path);
        reject("--export-rules", A, "docs=two\nlines");
        reject("--export-rules", "--veto", "stop\rnow", A, B);
        require(run(A, "docs=two\nlines", "--", source).get("selected").equals("build"), "legacy multiline CLI");
        for (String invalid : List.of(
                sample.replace("v1", "v2"), sample.replace("null", "false"), sample.replace("null", "\"--bad\""),
                sample.replace("null", "\"\""), sample.replace("null", "\"one\\ntwo\""),
                sample.replace("null", "\"STOP\",\"veto\":null"),
                sample.replace("null", "null,\"\\u0076eto\":\"x\""), sample.replace("null", "null,\"other\":1"),
                sample.replace(",\"veto\":null", ""), sample.replace("docs", "build"),
                sample.replace("docs", "-docs"), sample.replace("docs", "a=b"),
                sample.replace("broken link", "BUILD FAILURE"), sample.replace("broken link", " "),
                sample.replace("broken link", "one\\rtwo"), sample.replace("[\"docs\",\"broken link\"]", "[true,1]"),
                sample.replace("[\"docs\",\"broken link\"]", "[\"docs\"]"), "[]", "{}",
                sample + " ".repeat(65537), sample + "{}")) {
            Files.writeString(rules, invalid);
            reject("--rules", path, "--", source);
        }
        Files.write(rules, new byte[]{(byte) 0xff});
        reject("--rules", path, "--", source);
        Files.writeString(rules, sample + " ".repeat(65536 - sample.length()));
        require("build".equals(run("--rules", path, "--", source).get("selected")), "64 KiB boundary");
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
