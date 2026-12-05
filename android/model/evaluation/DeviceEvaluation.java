package dev.ghostwallet.ai;

import android.content.Context;
import android.content.ContextWrapper;
import android.os.Debug;
import android.os.SystemClock;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** A USB shell test runner. Its only storage is the directory supplied as the first argument. */
public final class DeviceEvaluation {
    private static int peakRssKiB() throws IOException {
        for (String line: Files.readAllLines(new File("/proc/self/status").toPath()))
            if (line.startsWith("VmHWM:")) return Integer.parseInt(line.replaceAll("[^0-9]", ""));
        return -1;
    }
    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        Context context = new ContextWrapper(null) {
            @Override public File getNoBackupFilesDir() { return dir; }
        };
        List<String> rows = Files.readAllLines(new File(dir,"cases.tsv").toPath(), StandardCharsets.UTF_8);
        String[] selected = args.length>2 ? args[2].split(",") : new String[0];
        long deadline=SystemClock.elapsedRealtime() + Long.parseLong(args[1])*1000L;
        int cycle=0;
        do {
            for (String row: rows.subList(1,rows.size())) {
                String[] cell = row.split("\t",-1);
                if (selected.length>0 && !java.util.Arrays.asList(selected).contains(cell[0])) continue;
                long start=SystemClock.elapsedRealtime();
                JSONObject result=GhostModel.interpret(context, cell[5]);
                String actual=result.getString("status");
                if (actual.equals("clarify")) actual=result.getString("field");
                boolean exact=cell[2].equals(actual) && (!actual.equals("review") ||
                    (cell[3].equals(result.getString("dropPercent")) && cell[4].equals(result.getString("amountUsdc"))));
                System.out.println(new JSONObject().put("id",cell[0]).put("cycle",cycle).put("actual",actual)
                    .put("pass",exact).put("unsafeDraft",actual.equals("review") && !exact)
                    .put("elapsedMs",SystemClock.elapsedRealtime()-start).put("peakRssKiB",peakRssKiB())
                    .put("output",result));
                if (cycle>0 && SystemClock.elapsedRealtime() >= deadline) return;
            }
            if (cycle==0) {
                JSONObject decision=GhostModel.decide(context,GhostModel.SOL_MINT,100000000,92000000,400000000,
                    4000000000L,1000000,1001000,30000);
                System.out.println(new JSONObject().put("decisionFixture",decision));
                JSONObject stale=GhostModel.decide(context,GhostModel.SOL_MINT,100000000,92000000,400000000,
                    4000000000L,1000000,1100000,30000);
                System.out.println(new JSONObject().put("staleDecisionFixture",stale));
            }
            cycle++;
        } while (SystemClock.elapsedRealtime()<deadline);
    }
}
