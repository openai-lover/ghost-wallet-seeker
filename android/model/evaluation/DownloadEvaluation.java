package dev.ghostwallet.ai;

import android.content.Context;
import android.content.ContextWrapper;
import android.os.SystemClock;
import java.io.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Wi-Fi clean-download timing. The path must be a new disposable directory. */
public final class DownloadEvaluation {
    public static void main(String[] args) throws Exception {
        File box=new File(args[0]);
        if (box.exists()) throw new IOException("Choose an unused test path");
        Context c=new ContextWrapper(null) { @Override public File getNoBackupFilesDir(){return box;} };
        AtomicBoolean stop=new AtomicBoolean(false);
        long start=SystemClock.elapsedRealtime();
        try {
            GhostModel.download(c,(n,total)->{if(n>=1_048_576)stop.set(true);},stop);
            throw new AssertionError("expected a paused transfer");
        } catch(InterruptedIOException expected) {
            if (!stop.get()) throw expected;
        }
        long partial=GhostModel.downloaded(c);
        if (partial<=0 || partial>=GhostModel.BYTES || GhostModel.ready(c)) throw new AssertionError("resume state invalid");
        System.out.println("PASS pause after "+partial+" bytes; elapsedMs="+(SystemClock.elapsedRealtime()-start));
        stop.set(false);
        GhostModel.download(c,(n,total)->{},stop);
        if(!GhostModel.ready(c)) throw new AssertionError("model missing after resume");
        System.out.println("PASS clean HTTPS install with actual interruption, resume and SHA-256; elapsedMs="+(SystemClock.elapsedRealtime()-start));
    }
}
