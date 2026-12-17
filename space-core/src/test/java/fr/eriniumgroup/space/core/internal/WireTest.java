package fr.eriniumgroup.space.core.internal;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import org.junit.jupiter.api.Test;

class WireTest {
    @Test
    void aLengthBeyondWhatIsLeftIsRefusedBeforeAllocating() {
        byte[] claims = Wire.bytes(out -> {
            out.writeInt(1 << 24);
            out.writeByte(1);
        });
        IOException refused = assertThrows(IOException.class, () -> Wire.read(claims, Wire::blob));
        assertTrue(String.valueOf(refused.getMessage()).contains("invalid length"), "read anyway: " + refused);
    }
}
