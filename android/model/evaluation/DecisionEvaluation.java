package dev.ghostwallet.ai;

import android.content.Context;
import android.content.ContextWrapper;
import org.json.JSONObject;
import java.io.File;

/** Fixed round inputs; all quantities are fictional. */
public final class DecisionEvaluation {
    public static void main(String[] args) throws Exception {
        File dir=new File(args[0]);
        Context c=new ContextWrapper(null){@Override public File getNoBackupFilesDir(){return dir;}};
        long[][] cases={{92000000,400000000,4000000000L},{118000000,0,900000000},{100000000,0,0}};
        for(long[] v:cases){
            JSONObject r=GhostModel.decide(c,GhostModel.SOL_MINT,100000000,v[0],v[1],v[2],1000000,1001000,30000);
            if(!r.getString("origin").equals("local_model"))throw new AssertionError(r.toString());
            if(v[1]==0 && r.getString("action").equals("BUY"))throw new AssertionError("overspend");
            if(v[2]==0 && r.getString("action").equals("SELL"))throw new AssertionError("oversell");
            System.out.println(r);
        }
    }
}
