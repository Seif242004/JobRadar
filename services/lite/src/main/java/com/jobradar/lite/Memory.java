package com.jobradar.lite;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.nio.file.Files;
import java.nio.file.Path;

/** One line on memory use, for the startup log: heap, metaspace-and-friends, and the whole process. */
final class Memory {

    private Memory() {
    }

    static String report() {
        MemoryMXBean bean = ManagementFactory.getMemoryMXBean();
        long heap = bean.getHeapMemoryUsage().getUsed() >> 20;
        long nonHeap = bean.getNonHeapMemoryUsage().getUsed() >> 20;
        return "heap " + heap + " MB, non-heap " + nonHeap + " MB, process " + rssMegabytes() + " MB";
    }

    /** Resident set size from /proc (Linux); -1 elsewhere. */
    static long rssMegabytes() {
        try {
            for (String line : Files.readAllLines(Path.of("/proc/self/status"))) {
                if (line.startsWith("VmRSS:")) {
                    return Long.parseLong(line.replaceAll("\\D", "")) >> 10;
                }
            }
        } catch (IOException | RuntimeException e) {
            // Not Linux, or no /proc: report nothing.
        }
        return -1;
    }
}
