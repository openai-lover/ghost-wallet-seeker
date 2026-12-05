package dev.ghostwallet.ai;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Exercises the production storage cutoff while leaving the device's real storage untouched. */
public final class StorageGuardTest {
    private static File reportedFree(long bytes) {
        return new File("synthetic-storage-capacity") {
            @Override public long getUsableSpace(){return bytes;}
        };
    }
    public static void main(String[] args) throws Exception {
        Method requireSpace=GhostModel.class.getDeclaredMethod("requireSpace",File.class,long.class);
        requireSpace.setAccessible(true);
        long requested=GhostModel.BYTES, margin=16*1024*1024;
        try {
            requireSpace.invoke(null,reportedFree(requested+margin-1),requested);
            throw new AssertionError("low storage accepted");
        } catch(InvocationTargetException expected) {
            if(!(expected.getCause() instanceof IOException)) throw expected;
        }
        requireSpace.invoke(null,reportedFree(requested+margin),requested);
        requireSpace.invoke(null,reportedFree(262144+margin),262144);
        System.out.println("PASS 3 synthetic free-space boundaries");
    }
}
