// SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
// SPDX-License-Identifier: Apache-2.0
package io.synexia.chromellm.chrome.experimental;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.List;

/**
 * A named test double for the restored runner's command-line contract. It loads no library and no
 * model: {@code <capture> <mode>} precede the runner arguments. Each start appends its process ID
 * and arguments to the capture file.
 */
public final class FakeChromeMlRunnerMain {
    private FakeChromeMlRunnerMain() { }

    public static void main(String[] args) throws Exception {
        Path capture = Path.of(args[0]);
        String mode = args[1];
        List<String> runner = Arrays.asList(args).subList(2, args.length);
        Files.writeString(capture, "start " + ProcessHandle.current().pid() + "\n" + String.join("\n", runner)
                + "\nend\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        Path prompt = Path.of(value(runner, "--prompt-file"));
        Path result = Path.of(value(runner, "--result-file"));
        if (Files.exists(result)) System.exit(14);
        System.out.println("generate_output status=1 text=diagnostic");
        switch (mode) {
            case "ok" -> Files.write(result, concat("echo:".getBytes(StandardCharsets.UTF_8),
                    Files.readAllBytes(prompt)), StandardOpenOption.CREATE_NEW);
            case "empty" -> Files.write(result, " \n".getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE_NEW);
            case "badutf8" -> Files.write(result, new byte[] {(byte) 0xc3, (byte) 0x28}, StandardOpenOption.CREATE_NEW);
            case "huge" -> Files.write(result, new byte[ChromeMlBackend.MAX_RESULT_BYTES + 1],
                    StandardOpenOption.CREATE_NEW);
            case "noresult" -> { }
            case "crash" -> {
                System.out.println("vectored_exception code=0xc0000005 address=0000000000000000");
                System.exit(230);
            }
            case "status5" -> System.exit(5);
            case "hang" -> Thread.sleep(120_000);
            default -> System.exit(99);
        }
        System.exit(0);
    }

    private static String value(List<String> args, String name) {
        int index = args.indexOf(name);
        if (index < 0 || index + 1 >= args.size()) System.exit(11);
        return args.get(index + 1);
    }

    private static byte[] concat(byte[] left, byte[] right) {
        byte[] joined = Arrays.copyOf(left, left.length + right.length);
        System.arraycopy(right, 0, joined, left.length, right.length);
        return joined;
    }
}
