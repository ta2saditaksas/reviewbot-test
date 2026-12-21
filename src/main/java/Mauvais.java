public class Mauvais {
    public int f(int x) {
        int inutile = 3;
        try {
            return 10 / x;
        } catch (ArithmeticException e) {
        }
        return 0;
    }
}
