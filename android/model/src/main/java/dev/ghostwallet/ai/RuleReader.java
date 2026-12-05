package dev.ghostwallet.ai;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** An inference draft has to agree with a second, deliberately narrow check of the original sentence. */
public final class RuleReader {
    private RuleReader() {}
    private static final String NUMBER = "([0-9]{1,8}(?:\\.[0-9]{1,6})?)";
    private static final String END = "\\s*[.!?。]?";
    private static Pattern pattern(String text) { return Pattern.compile(text, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE); }
    private static final String EN = "(?:if|when)\\s+SOL\\s+(?:falls|drops|dips|is\\s+down)\\s+(?:by\\s+)?" + NUMBER
        + "\\s*%\\s+(?:from|below)\\s+(?:(?:the|its)\\s+)?(?:match\\s+(?:start|open(?:ing)?(?:\\s+price)?)|start(?:ing)?\\s+price|opening\\s+price)";
    private static final String BUY = "(?:buy|purchase)\\s+(?:SOL\\s+(?:for|with)\\s+)?" + NUMBER
        + "\\s*USDC(?:\\s+(?:of|worth\\s+of)\\s+SOL)?(?:\\s+once)?";
    private static final Pattern EN_FORWARD = pattern(EN + "\\s*[,;]?\\s*" + BUY + END);
    private static final Pattern EN_REVERSE = pattern(BUY + "\\s+" + EN + END);
    private static final Pattern MISSING_REFERENCE_EN = pattern("(?:if|when)\\s+SOL\\s+(?:falls|drops|dips)\\s+(?:by\\s+)?" + NUMBER + "\\s*%\\s*[,;]?\\s*" + BUY + END);
    private static final Pattern MISSING_AMOUNT_EN = pattern(EN + "\\s*[,;]?\\s*(?:buy|purchase)\\s+(?:some\\s+|more\\s+)?SOL" + END);
    private static final Pattern MISSING_REFERENCE_KO = pattern("SOL이\\s*" + NUMBER + "\\s*(?:%|퍼센트)\\s*(?:빠지면|떨어지면|하락하면|내리면)\\s*"
        + NUMBER+"\\s*USDC\\s*(?:만큼|어치|로)?\\s*(?:매수해줘|사줘|사자)" + END);
    private static final Pattern MISSING_AMOUNT_KO = pattern("SOL이\\s*(?:시작가|시작\\s*가격)(?:에서|보다|\\s*대비)\\s*" + NUMBER +
        "\\s*(?:%|퍼센트)\\s*(?:빠지면|떨어지면|하락하면|내리면)\\s*(?:많이|조금|더)?\\s*(?:사줘|매수해줘|사자)" + END);
    private static final Pattern KO = pattern("(?:SOL(?:이)?\\s*)?(?:시작가|시작\\s*가격|시작\\s*때|경기\\s*시작가)(?:에서|보다|\\s*대비)\\s*"
        + NUMBER + "\\s*(?:%|퍼센트)\\s*(?:빠지면|떨어지면|하락하면|내리면)\\s*[,;]?\\s*(?:SOL(?:을)?\\s*)?"
        + NUMBER + "\\s*USDC\\s*(?:만큼|어치|로|만)?\\s*(?:SOL(?:을)?\\s*)?(?:한\\s*번\\s*)?(?:매수(?:해줘|한다|하기|해|하자)?|사줘|사자|산다|사기|사)" + END);
    static final String SYSTEM = "You are a literal SOL practice strategy reader, not an adviser. Read English or Korean. "
        + "For an explicit buy of SOL for a fixed USDC amount after a percentage decline from match opening price, emit "
        + "BUY_DIP|drop percent|USDC amount, copying the two numbers with their exact units. Example: If SOL falls 4% from the opening price, buy 12 USDC => BUY_DIP|4|12. "
        + "If the reference or amount is missing, ask REFERENCE or AMOUNT. Emit MANUAL for selling, negation, staking, caps, compound rules, other assets or unclear scope. "
        + "Never invent an amount or change direction. Only return one record.";
    static final String GRAMMAR = "root ::= \"BUY_DIP|\" num \"|\" num | \"REFERENCE\" | \"AMOUNT\" | \"MANUAL\"\n"
        + "num ::= [0-9]{1,8} (\".\" [0-9]{1,6})?\n";

    static String prompt(String system, String user) {
        if (user.length() > 700 || user.contains("<|") || user.contains("</think>")) throw new IllegalArgumentException("Input contains unsupported tokens");
        return "<|im_start|>system\n" + system + "<|im_end|>\n<|im_start|>user\n" + user
            + "<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n";
    }
    public static final class Result {
        public final String status, field, percent, amount;
        Result(String status, String field, String percent, String amount) {
            this.status=status; this.field=field; this.percent=percent; this.amount=amount;
        }
    }
    private static String[] sourceFields(String input) {
        Matcher m = EN_FORWARD.matcher(input);
        if (m.matches()) return new String[]{m.group(1),m.group(2)};
        m = EN_REVERSE.matcher(input);
        if (m.matches()) return new String[]{m.group(2),m.group(1)};
        m = KO.matcher(input);
        if (m.matches() && input.toUpperCase(Locale.ROOT).contains("SOL")) return new String[]{m.group(1),m.group(2)};
        return null;
    }
    static Result verify(String input, String model) {
        String text=input.trim();
        if (MISSING_REFERENCE_EN.matcher(text).matches() || MISSING_REFERENCE_KO.matcher(text).matches())
            return new Result("clarify","reference","","");
        if (MISSING_AMOUNT_EN.matcher(text).matches() || MISSING_AMOUNT_KO.matcher(text).matches())
            return new Result("clarify","amount","","");
        String[] parts = model.trim().split("\\|", -1);
        String[] src = sourceFields(text);
        if (src != null && parts.length == 3 && parts[0].equals("BUY_DIP")) {
            try {
                BigDecimal drop = new BigDecimal(src[0]), amount = new BigDecimal(src[1]);
                if (drop.signum() > 0 && drop.compareTo(new BigDecimal("100")) < 0 && drop.stripTrailingZeros().scale() <= 2
                    && amount.signum() > 0 && amount.compareTo(new BigDecimal("400")) <= 0) {
                    BigDecimal inferredDrop = new BigDecimal(parts[1]), inferredAmount = new BigDecimal(parts[2]);
                    boolean agreed = drop.compareTo(inferredDrop) == 0 && amount.compareTo(inferredAmount) == 0;
                    // Only the literal source values can be offered. A mismatch still requires manual consent.
                    return new Result(agreed ? "review" : "manual", agreed ? "" : "source_numbers",
                        drop.stripTrailingZeros().toPlainString(), amount.stripTrailingZeros().toPlainString());
                }
            } catch (NumberFormatException ignored) { /* A malformed generation goes to manual review. */ }
        }
        if (parts.length == 1 && (parts[0].equals("REFERENCE") || parts[0].equals("AMOUNT")))
            return new Result("clarify", parts[0].toLowerCase(Locale.ROOT), "", "");
        return new Result("manual", "rule", "", "");
    }
}
