package fr.eriniumgroup.space.core.integrity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.integrity.PartWatch.Reading;
import org.junit.jupiter.api.Test;

class PartWatchTest {

    @Test
    void countsEachLossOnce() {
        Reading first = PartWatch.of(1).read(0.7, 10);
        assertEquals(-0.3, first.change(), 1e-12);
        assertEquals(0, first.after().read(0.7, 11).change());
        assertEquals(0.1, first.after().read(0.8, 12).change(), 1e-12);
    }

    /** Une santé rendue en simple précision n'est pas une perte ; mille petites pertes finissent par compter. */
    @Test
    void keepsWhatIsTooSmallToCount() {
        PartWatch watch = PartWatch.of(0.3);
        assertEquals(0, watch.read((float) 0.3, 1).change());
        double lost = 0;
        for (int i = 1; i <= 1000; i++) {
            Reading reading = watch.read(0.3 - i * 1e-6, i);
            watch = reading.after();
            lost += reading.change();
        }
        assertEquals(-1e-3, lost, PartWatch.SAME);
    }

    /** L'engin revient intact un instant, puis tel qu'on l'a voulu. */
    @Test
    void waitsForWhatItAsked() {
        PartWatch watch = PartWatch.of(1).ask(0.4, 1, 100);
        assertTrue(watch.waiting());
        assertEquals(0.4, watch.expected());
        assertEquals(0, watch.read(1, 101).change());
        assertEquals(0, watch.read(1, 110).change());
        assertTrue(watch.read(1, 110).after().waiting());
        Reading heard = watch.read(0.4, 103);
        assertEquals(0, heard.change());
        assertFalse(heard.after().waiting());
        assertEquals(-0.1, heard.after().read(0.3, 104).change(), 1e-12);
    }

    /** Une réparation qu'on lit encore comme avant n'est pas une perte. */
    @Test
    void aRepairIsNotALoss() {
        PartWatch watch = PartWatch.of(0.2).ask(0.9, 0.2, 100);
        assertEquals(0, watch.read(0.2, 105).change());
        assertTrue(watch.read(0.2, 105).after().waiting());
        // Frappée au moment où elle est réparée.
        assertEquals(-0.15, watch.read(0.75, 105).change(), 1e-12);
    }

    /** Demander ce qu'elle a déjà : rien ne bougera, l'attente finit quand même. */
    @Test
    void whatItAlreadyHasIsHeardAtOnce() {
        PartWatch watch = PartWatch.of(1).ask(1, 1, 100);
        assertTrue(watch.read(1, 101).after().waiting());
        assertFalse(watch.read(1, 102).after().waiting());
    }

    /** Relue dès que la santé demandée peut être posée, et plus dès qu'on l'a lue. */
    @Test
    void listensUntilItIsHeard() {
        PartWatch watch = PartWatch.of(0).ask(1, 0, 100);
        assertFalse(watch.listening(101));
        assertTrue(watch.listening(102));
        PartWatch heard = watch.read(1, 102).after();
        assertFalse(heard.listening(103));
        assertEquals(-1, heard.read(0, 104).change());
    }

    @Test
    void asksAgainAfterAWhile() {
        PartWatch watch = PartWatch.of(1).ask(0.4, 1, 100);
        assertFalse(watch.overdue(119));
        assertTrue(watch.overdue(120));
        assertFalse(PartWatch.of(1).overdue(10_000));
    }
}
