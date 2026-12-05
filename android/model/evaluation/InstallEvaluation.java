package dev.ghostwallet.ai;

import android.content.Context;
import android.content.ContextWrapper;
import android.os.SystemClock;
import java.io.*;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicBoolean;

/** Runs in its own disposable shell directory. The parent supplies a verified GGUF. */
public final class InstallEvaluation {
    public static void main(String[] args) throws Exception {
        File box=new File(args[0],"installer");
        Context c=new ContextWrapper(null) { @Override public File getNoBackupFilesDir(){return box;} };
        File upstream=new File(new File(args[0],"models"),GhostModel.FILENAME);
        File dir=new File(box,"models");
        File finalFile=new File(dir,GhostModel.FILENAME);
        File part=new File(dir,GhostModel.FILENAME+".part");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("test directory unavailable");
        GhostModel.Progress p=(n,total)->{};
        AtomicBoolean stop=new AtomicBoolean(false);
        try {
            GhostModel.importModel(c,new ByteArrayInputStream(new byte[8]),p,stop);
            throw new AssertionError("short file accepted");
        } catch (EOFException expected) { System.out.println("PASS truncated import rejected"); }
        try (InputStream in=new FileInputStream(upstream)) {
            try {
                GhostModel.importModel(c,in,(n,total)->{if(n>0)stop.set(true);},stop);
                throw new AssertionError("cancelled import accepted");
            } catch (InterruptedIOException expected) {System.out.println("PASS cancellation preserved install state");}
        }
        stop.set(false);
        try (InputStream in=new FilterInputStream(new FileInputStream(upstream)) {
            boolean changed=false;
            @Override public int read(byte[] b,int off,int len) throws IOException {
                int n=super.read(b,off,len);if(!changed && n>0){b[off]^=1;changed=true;}return n;
            }
        }) {
            try { GhostModel.importModel(c,in,p,stop);throw new AssertionError("damaged model accepted"); }
            catch(IOException expected){ if(!expected.getMessage().contains("checksum mismatch")) throw expected;
                System.out.println("PASS full-size same-length checksum corruption rejected"); }
        }
        if (GhostModel.ready(c)) throw new AssertionError("invalid file published");
        long start=SystemClock.elapsedRealtime();
        try (InputStream in=new FileInputStream(upstream)){GhostModel.importModel(c,in,p,stop);}
        if (!GhostModel.ready(c)) throw new AssertionError("valid model missing");
        System.out.println("PASS offline model import and SHA-256, elapsedMs="+(SystemClock.elapsedRealtime()-start));
        if (args.length>1 && args[1].equals("range")) {
            Files.move(finalFile.toPath(), part.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            try (RandomAccessFile f=new RandomAccessFile(part,"rw")){f.setLength(GhostModel.BYTES-262144);}
            GhostModel.download(c,p,stop);
            if(!GhostModel.ready(c)) throw new AssertionError("resume not committed");
            System.out.println("PASS production HTTPS range resume and full checksum");
        }
    }
}
