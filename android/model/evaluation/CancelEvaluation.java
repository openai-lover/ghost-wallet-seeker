package dev.ghostwallet.ai;

import android.content.Context;
import android.content.ContextWrapper;
import java.io.File;
import java.util.concurrent.*;

public final class CancelEvaluation {
    public static void main(String[] args) throws Exception {
        File base=new File(args[0]);
        Context c=new ContextWrapper(null) { @Override public File getNoBackupFilesDir(){return base;} };
        String draft="If SOL falls 6.25% from the opening price, buy 17 USDC";
        if(!"review".equals(GhostModel.interpret(c,draft).getString("status"))) throw new AssertionError("warm-up failed");
        ExecutorService executor=Executors.newSingleThreadExecutor();
        try {
            CountDownLatch started=new CountDownLatch(1);
            Future<?> f=executor.submit(()->{started.countDown();return GhostModel.interpret(c,draft);});
            if(!started.await(5,TimeUnit.SECONDS)) throw new AssertionError("inference did not start");
            Thread.sleep(350);
            GhostModel.cancel();
            try { f.get(5,TimeUnit.SECONDS);throw new AssertionError("cancelled inference returned a draft"); }
            catch(ExecutionException e){
                if(!(e.getCause() instanceof IllegalStateException) && !(e.getCause() instanceof java.io.InterruptedIOException))throw e;
                System.out.println("PASS in-flight inference returned an error after cancellation");
            }
            if(!"review".equals(GhostModel.interpret(c,draft).getString("status")))throw new AssertionError("retry failed");
            System.out.println("PASS same original sentence produced a correct review after retry");
        } finally { executor.shutdownNow(); }
    }
}
