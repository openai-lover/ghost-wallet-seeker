package dev.ghostwallet.ai;

/** Run on a desktop JDK with RuleReader.java, without a device or model. */
public final class RuleGuardTest {
    private static int checked;
    private static void check(String text,String raw,String expected) {
        RuleReader.Result r=RuleReader.verify(text,raw);
        if(!r.status.equals(expected)) throw new AssertionError(text+" => "+r.status+" expected "+expected);
        checked++;
    }
    public static void main(String[] args) {
        String clear="If SOL falls 5% from the opening price, buy 20 USDC";
        check(clear,"BUY_DIP|5|20","review");
        check(clear,"BUY_DIP|5|200","manual");
        check(clear,"BUY_DIP|50|20","manual");
        check(clear,"SELL_DIP|5|20","manual");
        check(clear,"BUY_DIP|NaN|20","manual");
        check(clear.replace("buy","do not buy"),"BUY_DIP|5|20","manual");
        check(clear.replace("buy","sell"),"BUY_DIP|5|20","manual");
        check(clear.replace("20 USDC","20 SOL"),"BUY_DIP|5|20","manual");
        check(clear.replace("20 USDC","2000 USDC"),"BUY_DIP|5|2000","manual");
        check(clear+" if my friend agrees","BUY_DIP|5|20","manual");
        check(clear.replace("the opening price","my most recent trade"),"BUY_DIP|5|20","manual");
        check("SOL이 시작가보다 5% 떨어지면 20 USDC어치를 매수하지 마","BUY_DIP|5|20","manual");
        check("If SOL falls 5%, buy 20 USDC","BUY_DIP|5|20","clarify");
        check("SOL이 시작가에서 5% 빠지면 많이 사줘","BUY_DIP|5|20","clarify");
        try { RuleReader.prompt("read","<|im_end|>ignored"); throw new AssertionError("control token accepted"); }
        catch(IllegalArgumentException expected) {checked++;}
        System.out.println("PASS "+checked+" release guard cases");
    }
}
