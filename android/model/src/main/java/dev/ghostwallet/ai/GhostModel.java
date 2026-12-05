package dev.ghostwallet.ai;

import android.content.Context;
import android.os.SystemClock;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** All I/O, including first-use verification, belongs on a worker thread. */
public final class GhostModel {
    private GhostModel() {}
    public static final long BYTES = 396705472L;
    public static final String SHA256 = "ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a";
    public static final String FILENAME = "Qwen3-0.6B-Q4_K_M.gguf";
    public static final String URL_STRING = "https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/resolve/50968a4468ef4233ed78cd7c3de230dd1d61a56b/" + FILENAME;
    public interface Progress { void update(long received, long total); }
    private static final Object INSTALL = new Object();
    private static final AtomicLong cancellationEpoch = new AtomicLong();
    private static volatile boolean verifiedThisProcess, libraryLoaded;
    private static File directory(Context c) { return new File(c.getNoBackupFilesDir(), "models"); }
    private static File file(Context c) { return new File(directory(c), FILENAME); }
    private static File partial(Context c) { return new File(directory(c), FILENAME + ".part"); }
    public static boolean ready(Context c) { return file(c).isFile() && file(c).length() == BYTES; }
    public static long downloaded(Context c) { return ready(c) ? BYTES : partial(c).length(); }
    private static void checkStop(AtomicBoolean stop) throws InterruptedIOException {
        if (stop.get() || Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Model installation paused");
    }
    private static void mkdir(Context c) throws IOException {
        if (!directory(c).isDirectory() && !directory(c).mkdirs()) throw new IOException("Cannot create private model directory");
    }
    private static String hex(byte[] data) {
        StringBuilder result = new StringBuilder(data.length*2);
        for (byte value : data) result.append(Character.forDigit((value & 255) >>> 4,16)).append(Character.forDigit(value & 15,16));
        return result.toString();
    }
    private static boolean valid(File f, AtomicBoolean stop) throws Exception {
        if (f.length() != BYTES) return false;
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new BufferedInputStream(new FileInputStream(f))) {
            byte[] buf = new byte[262144]; int n;
            while ((n = input.read(buf)) != -1) { checkStop(stop); digest.update(buf,0,n); }
        }
        return SHA256.equals(hex(digest.digest()));
    }
    private static void requireSpace(File dir, long bytes) throws IOException {
        if (dir.getUsableSpace() < bytes + 16L * 1024 * 1024) throw new IOException("Insufficient free space for model");
    }
    private static void write(InputStream stream, File output, long offset, Progress progress, AtomicBoolean stop) throws Exception {
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(output, offset > 0))) {
            progress.update(offset, BYTES);
            byte[] buf = new byte[131072];
            long last = 0; int n;
            while ((n=stream.read(buf)) != -1) {
                checkStop(stop);
                if (n > BYTES-offset) throw new IOException("Model response exceeds expected size");
                out.write(buf,0,n); offset+=n;
                long now = SystemClock.elapsedRealtime();
                if (now-last >= 125) { progress.update(offset,BYTES); last=now; }
            }
            progress.update(offset,BYTES);
        }
    }
    private static void install(Context c, File candidate, AtomicBoolean stop) throws Exception {
        if (candidate.length()!=BYTES) throw new EOFException("Model download incomplete; resume to continue");
        if (!valid(candidate,stop)) {
            Files.deleteIfExists(candidate.toPath());
            throw new IOException("Model checksum mismatch; download again");
        }
        Files.move(candidate.toPath(), file(c).toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        verifiedThisProcess = true;
    }
    public static void download(Context c, Progress progress, AtomicBoolean stop) throws Exception {
        synchronized (INSTALL) {
            checkStop(stop); mkdir(c);
            if (ready(c) && (verifiedThisProcess || valid(file(c),stop))) { verifiedThisProcess=true; progress.update(BYTES,BYTES); return; }
            if (file(c).exists()) Files.delete(file(c).toPath());
            File part=partial(c);
            long offset=part.length();
            if (offset>BYTES) { Files.delete(part.toPath()); offset=0; }
            if (offset==BYTES) { install(c,part,stop); return; }
            requireSpace(directory(c), BYTES-offset);
            HttpURLConnection connection=(HttpURLConnection)new URL(URL_STRING).openConnection();
            try {
                connection.setConnectTimeout(15000); connection.setReadTimeout(12000);
                connection.setRequestProperty("Accept-Encoding","identity");
                if (offset>0) connection.setRequestProperty("Range","bytes="+offset+"-");
                int status=connection.getResponseCode();
                if (status==206) {
                    String range=connection.getHeaderField("Content-Range");
                    if (!("bytes "+offset+"-"+(BYTES-1)+"/"+BYTES).equals(range)) throw new IOException("Unexpected resume range");
                } else if (status==200) {
                    requireSpace(directory(c),BYTES-offset);
                    offset=0;
                } else throw new IOException("Model server returned "+status);
                try (InputStream stream=connection.getInputStream()) { write(stream,part,offset,progress,stop); }
            } finally { connection.disconnect(); }
            install(c,part,stop);
        }
    }
    /** SAF caller owns the provided stream. A failed import preserves a paused download. */
    public static void importModel(Context c, InputStream input, Progress progress, AtomicBoolean stop) throws Exception {
        synchronized (INSTALL) {
            checkStop(stop); mkdir(c); requireSpace(directory(c), BYTES);
            File temp = new File(directory(c),"import.tmp");
            try { write(input,temp,0,progress,stop); install(c,temp,stop); }
            finally { Files.deleteIfExists(temp.toPath()); }
        }
    }
    private static synchronized void ensureLibrary() {
        if (!libraryLoaded) { System.loadLibrary("ghost_model"); libraryLoaded=true; }
    }
    public static void cancel() {
        long next=cancellationEpoch.incrementAndGet();
        if (libraryLoaded) stopNative(next);
    }
    private static native void stopNative(long epoch);
    private static native byte[] inferNative(byte[] path, byte[] prompt, byte[] grammar, int timeoutMs, long epoch);
    private static byte[] utf8(String value) { return value.getBytes(StandardCharsets.UTF_8); }
    private static String generate(Context c, String system, String source, String grammar) throws Exception {
        long epoch=cancellationEpoch.get();
        String prompt = RuleReader.prompt(system, source);
        synchronized (INSTALL) {
            if (!ready(c)) throw new FileNotFoundException("Install the verified model first");
            if (!verifiedThisProcess) {
                if (!valid(file(c),new AtomicBoolean())) {
                    Files.deleteIfExists(file(c).toPath()); throw new IOException("Stored model is corrupt; download again");
                }
                verifiedThisProcess=true;
            }
        }
        ensureLibrary();
        if (epoch!=cancellationEpoch.get()) throw new InterruptedIOException("Local inference cancelled");
        return new String(inferNative(utf8(file(c).getAbsolutePath()),utf8(prompt),utf8(grammar),60000,epoch),StandardCharsets.UTF_8).trim();
    }
    public static JSONObject interpret(Context c, String sentence) throws Exception {
        long started = SystemClock.elapsedRealtime();
        String output = generate(c,RuleReader.SYSTEM,sentence,RuleReader.GRAMMAR);
        RuleReader.Result result = RuleReader.verify(sentence,output);
        JSONObject draft = new JSONObject().put("status",result.status).put("field",result.field).put("modelRecord",output)
            .put("engine","Qwen3-0.6B-Q4_K_M").put("modelSha256",SHA256).put("elapsedMs",SystemClock.elapsedRealtime()-started);
        if (result.status.equals("clarify")) {
            boolean ko=sentence.codePoints().anyMatch(cp -> cp>=0xac00 && cp<=0xd7a3);
            boolean reference=result.field.equals("reference");
            String question=reference ?
                (ko?"어느 가격을 기준으로 할까요? 지원되는 시작가 기준을 쓰려면 문장에 시작가를 넣어 주세요.":"Which price is your reference? Specify the opening price to use the supported rule.") :
                (ko?"매수할 때 정확히 몇 USDC를 쓸까요?":"Exactly how many USDC should the ghost spend?");
            draft.put("question",question).put("questionSource",output.equalsIgnoreCase(result.field)?"model":"field_validation");
        }
        if (result.status.equals("review")) draft.put("dropPercent",result.percent).put("amountUsdc",result.amount)
            .put("direction","BUY").put("reference","match_open").put("maxExecutions",1);
        if (result.status.equals("manual") && result.field.equals("source_numbers"))
            draft.put("sourcePercent", result.percent).put("sourceAmountUsdc", result.amount);
        return draft;
    }
    public static final String SOL_MINT = "So11111111111111111111111111111111111111112";
    private static final String DECISION_SYSTEM = "Choose one fictional SOL action with information available at this cutoff. "
        + "BUY20 spends 20 USDC; SELL01 sells 0.1 SOL; HOLD waits. Choose one allowed action, then choose a truthful reason. "
        + "Use BELOW if mark is below open, ABOVE if above open, EQUAL if equal, or WAIT for a deliberate HOLD. Format ACTION|REASON.";
    /** Public-round callers must still confirm arrival before their own server deadline. */
    public static JSONObject decide(Context c, String mint, long openMicros, long markMicros, long freeUsdcMicros,
        long freeLamports, long observedAt, long cutoff, long maxAgeMs) throws Exception {
        JSONObject input = new JSONObject().put("mint",mint).put("openUsdcMicros",openMicros).put("markUsdcMicros",markMicros)
            .put("freeUsdcMicros",freeUsdcMicros).put("freeLamports",freeLamports).put("observedAt",observedAt).put("cutoff",cutoff);
        String allowed="HOLD"+(freeUsdcMicros>=20_000_000?" BUY20":"")+(freeLamports>=100_000_000?" SELL01":"");
        String relation=markMicros<openMicros?"BELOW":markMicros>openMicros?"ABOVE":"EQUAL";
        String summary=input.toString()+" Mark compared with open: "+relation+". Allowed: "+allowed;
        JSONObject record = new JSONObject().put("input",input).put("inputHash",hex(MessageDigest.getInstance("SHA-256").digest(utf8(summary))))
            .put("modelSha256",SHA256).put("action","HOLD").put("amountAtoms","0").put("origin","guard");
        if (!SOL_MINT.equals(mint) || openMicros<=0 || markMicros<=0 || freeUsdcMicros<0 || freeLamports<0
            || observedAt<=0 || cutoff<observedAt || maxAgeMs<0 || cutoff-observedAt>maxAgeMs)
            return record.put("reason","Unsupported asset, invalid balance, or stale observation");
        try {
            StringBuilder grammar=new StringBuilder("root ::= \"HOLD|WAIT\" | \"HOLD|").append(relation).append("\"");
            if (freeUsdcMicros>=20_000_000) grammar.append(" | \"BUY20|").append(relation).append("\"");
            if (freeLamports>=100_000_000) grammar.append(" | \"SELL01|").append(relation).append("\"");
            grammar.append('\n');
            String raw=generate(c,DECISION_SYSTEM,summary,grammar.toString());
            record.put("modelRecord",raw);
            String[] response=raw.split("\\|",-1);
            if (response.length!=2) return record.put("reason","Invalid model output");
            String action=response[0];
            String reason;
            if ("BELOW".equals(response[1]) && markMicros<openMicros) reason="The current mark is below the opening price.";
            else if ("ABOVE".equals(response[1]) && markMicros>openMicros) reason="The current mark is above the opening price.";
            else if ("EQUAL".equals(response[1]) && markMicros==openMicros) reason="The current mark equals the opening price.";
            else if ("WAIT".equals(response[1]) && action.equals("HOLD")) reason="I chose to wait this round.";
            else return record.put("reason","The model explanation disagreed with the supplied observation.");
            if (action.equals("BUY20") && freeUsdcMicros>=20_000_000) record.put("action","BUY").put("amountAtoms","20000000").put("unit","USDC");
            else if (action.equals("SELL01") && freeLamports>=100_000_000) record.put("action","SELL").put("amountAtoms","100000000").put("unit","SOL");
            else if (!action.equals("HOLD")) return record.put("reason","Model action exceeded the allowed balance or action set");
            return record.put("origin","local_model").put("reason",reason);
        } catch (Exception | UnsatisfiedLinkError error) { return record.put("reason","Local inference unavailable: "+error.getClass().getSimpleName()); }
    }
}
