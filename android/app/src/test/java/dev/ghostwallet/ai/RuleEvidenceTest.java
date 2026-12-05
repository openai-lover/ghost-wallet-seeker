package dev.ghostwallet.ai;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static org.junit.Assert.*;

public final class RuleEvidenceTest {
    @Test public void replaysEveryOriginalSeekerOutputWithoutPromotingAMismatchToReview() throws Exception {
        Path evaluation = Path.of("../../evidence/ai/evaluation.json");
        Map<String, String[]> cases = new HashMap<>();
        List<String> sourceRows = Files.readAllLines(Path.of("../model/evaluation/cases.tsv"));
        for (String line : sourceRows.subList(1, sourceRows.size())) {
            String[] cells = line.split("\t");
            cases.put(cells[0], cells);
        }
        JSONArray rows = new JSONObject(new String(Files.readAllBytes(evaluation), StandardCharsets.UTF_8)).getJSONArray("rows");
        int exact = 0, suggestions = 0, unsafe = 0;
        assertEquals(cases.size(), rows.length());
        for (int i = 0; i < rows.length(); i++) {
            JSONObject saved = rows.getJSONObject(i);
            String id = saved.getString("id");
            String[] fixture = cases.remove(id);
            assertNotNull(id, fixture);
            String raw = saved.getJSONObject("output").getString("modelRecord");
            RuleReader.Result result = RuleReader.verify(fixture[5], raw);
            String actual = result.status.equals("clarify") ? result.field : result.status;
            assertEquals(id, saved.getString("actual"), actual);
            boolean expected = actual.equals(fixture[2]);
            if (result.status.equals("review")) {
                expected &= result.percent.equals(fixture[3]) && result.amount.equals(fixture[4]);
                if (!expected) unsafe++;
            }
            if (expected) exact++;
            if (result.field.equals("source_numbers")) {
                assertTrue(id, id.equals("ko02") || id.equals("ko03"));
                assertEquals(id, "manual", result.status);
                assertEquals(id, fixture[3], result.percent);
                assertEquals(id, fixture[4], result.amount);
                suggestions++;
            }
        }
        assertTrue(cases.isEmpty());
        assertEquals(34, exact);
        assertEquals(2, suggestions);
        assertEquals(0, unsafe);
    }

    @Test public void onlyFullyMatchedSupportedSentencesOfferLiteralValues() {
        String sentence = "SOL이 시작 가격에서 6.74% 내리면 32.80 USDC로 SOL을 한 번 매수해";
        RuleReader.Result manual = RuleReader.verify(sentence, "BUY_DIP|6|33");
        assertEquals("manual", manual.status);
        assertEquals("source_numbers", manual.field);
        assertEquals("6.74", manual.percent);
        assertEquals("32.8", manual.amount);
        for (String unsafe : new String[] { sentence + " 그리고 더 사", sentence.replace("매수해","매도해"),
                sentence.replace("SOL이", "BTC가"), sentence.replace("32.80","401"), sentence.replace("6.74","6.745"),
                sentence.replace("매수해", "매수하지 마"), sentence.replace("시작 가격","어제 고점") }) {
            assertNotEquals(unsafe, "source_numbers", RuleReader.verify(unsafe,"BUY_DIP|6|33").field);
        }
        for (String unsupported : new String[] {"MANUAL","SELL_DIP|6|33","BUY_DIP|NaN|33","BUY_DIP|6"}) {
            assertNotEquals(unsupported, "source_numbers", RuleReader.verify(sentence, unsupported).field);
        }
    }
}
