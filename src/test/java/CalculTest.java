import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CalculTest {

    @Test
    void minRenvoieLePlusPetit() {
        assertEquals(2, Calcul.min(2, 5));
        assertEquals(2, Calcul.min(5, 2));
    }
}
