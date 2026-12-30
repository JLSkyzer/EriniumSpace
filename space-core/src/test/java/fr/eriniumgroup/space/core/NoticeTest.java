package fr.eriniumgroup.space.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class NoticeTest {
    @Test
    void theEnglishFillsItsSlotsWithNestedNotices() {
        Notice why = Notice.of("why", "%1$s of %2$s is missing", "air", 3);
        Notice said = Notice.of("job", "the job stopped at %1$s%%: %2$s", 40, why);
        assertEquals("the job stopped at 40%: air of 3 is missing", said.text());
        assertEquals(said.text(), said.toString());
        assertEquals(List.of("40", why), said.args());
    }

    @Test
    void severalAreSaidOneAfterTheOtherAndALiteralKeepsItsPercentSigns() {
        Notice all = Notice.all(List.of(Notice.literal("50% done"), Notice.literal("b"), Notice.literal("c")));
        assertEquals("50% done; b; c", all.text());
    }
}
