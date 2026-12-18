package com.triagedeck.learn.service;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.triagedeck.learn.api.ExamDocument;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ExamHandwritingCleanerTest {

    @Test
    void should_strip_handwritten_answer_prefixes() {
        assertThat(ExamHandwritingCleaner.cleanText("(B) 11. What's Sarah like?"))
                .isEqualTo("11. What's Sarah like?");
        assertThat(ExamHandwritingCleaner.cleanText("（A）12. Where is Sarah from?"))
                .isEqualTo("12. Where is Sarah from?");
        assertThat(ExamHandwritingCleaner.cleanText("B11. What does Sam have?"))
                .isEqualTo("11. What does Sam have?");
        assertThat(ExamHandwritingCleaner.cleanText("(0) 4. A. Good idea."))
                .isEqualTo("4. A. Good idea.");
        assertThat(ExamHandwritingCleaner.cleanText("(A) 1. A. Let's go. B. I want it. C. That's all."))
                .isEqualTo("1. A. Let's go. B. I want it. C. That's all.");
    }

    @Test
    void should_blank_bracket_and_underline_answers_but_keep_printed_content() {
        assertThat(ExamHandwritingCleaner.cleanText("Today I (C) say thank you to my teacher."))
                .isEqualTo("Today I ( ) say thank you to my teacher.");
        assertThat(ExamHandwritingCleaner.cleanText("We all love （ E ） because they're fun."))
                .isEqualTo("We all love （ ） because they're fun.");
        assertThat(ExamHandwritingCleaner.cleanText("I __B__ say thank you."))
                .isEqualTo("I ____ say thank you.");
        assertThat(ExamHandwritingCleaner.cleanText("I __C say thank you."))
                .isEqualTo("I __ say thank you.");
        assertThat(ExamHandwritingCleaner.cleanText("A. Chinese. B. Geography. C. PE."))
                .isEqualTo("A. Chinese. B. Geography. C. PE.");
        assertThat(ExamHandwritingCleaner.cleanText("(最可能的) relationship between Harry"))
                .isEqualTo("(最可能的) relationship between Harry");
        assertThat(ExamHandwritingCleaner.cleanText("(共5小题;每小题1分,计5分)"))
                .isEqualTo("(共5小题;每小题1分,计5分)");
        assertThat(ExamHandwritingCleaner.cleanText("A 5-year-old boy is reading."))
                .isEqualTo("A 5-year-old boy is reading.");
    }

    @Test
    void should_blank_answer_lines_and_numbered_answer_tokens() {
        assertThat(ExamHandwritingCleaner.cleanText("6. 7. B 8. A 9. D 10. C"))
                .isEqualTo("6. 7. ___ 8. ___ 9. ___ 10. ___");
        assertThat(ExamHandwritingCleaner.cleanText("26. C")).isEqualTo("26. ____");
        assertThat(ExamHandwritingCleaner.cleanText("26. C\n27. A\n28. E"))
                .isEqualTo("26. ____\n27. ____\n28. ____");
    }

    @Test
    void should_derive_clean_text_per_block_and_protect_table_edited_and_restored_blocks() {
        UUID cleanId = UUID.randomUUID();
        UUID editedId = UUID.randomUUID();
        UUID restoredId = UUID.randomUUID();
        UUID tableId = UUID.randomUUID();
        ExamDocument.ExamQuestion question = new ExamDocument.ExamQuestion(UUID.randomUUID(), "11",
                List.of(
                        block(cleanId, "text", "text", "(B) 11. What's Sarah like?"),
                        block(editedId, "text", "text", "(B) 11. What's Sarah like?").withText("手改题干", "(B) 11. What's Sarah like?"),
                        block(restoredId, "text", "text", "(A) 12. Where is Sarah from?"),
                        block(tableId, "table", "table", "<table><tr><td>B</td></tr></table>")),
                0, null, null);
        ExamDocument.ExamSection section = new ExamDocument.ExamSection(UUID.randomUUID(), "三、听力",
                "section", "", 0, 0, List.of(), List.of(question));
        ExamDocument.ExamPage page = new ExamDocument.ExamPage(UUID.randomUUID(), 0, "p.jpg",
                List.of(), List.of(), List.of(section));

        List<ExamDocument.ExamPage> cleaned = ExamHandwritingCleaner.apply(List.of(page), Set.of(restoredId));

        List<ExamDocument.ExamBlock> blocks = cleaned.get(0).sections().get(0).questions().get(0).blocks();
        assertThat(blocks.get(0).text()).isEqualTo("(B) 11. What's Sarah like?");
        assertThat(blocks.get(0).cleanText()).isEqualTo("11. What's Sarah like?");
        assertThat(blocks.get(1).cleanText()).isNull();
        assertThat(blocks.get(2).cleanText()).isNull();
        assertThat(blocks.get(3).cleanText()).isNull();
    }

    private static ExamDocument.ExamBlock block(UUID id, String kind, String type, String text) {
        return new ExamDocument.ExamBlock(id, kind, type, text, 0, 0, 1, 1, null, null, false);
    }
}
