public class Calcul {

    public int somme(int a, int b) {
        return a + b;
    }

    public int moyenne(int somme, int nombre) {
        return somme / nombre;
    }

    public int longueur(String texte) {
        return texte.length();
    }

        public static int max(int a, int b) {
        return a > b ? a : b;
    }
///
        public static int taille(String mot) {
        String vide = null;
        if (mot.isEmpty()) {
            return vide.length();
        }
        return mot.length();
    }
        public static int carre(int x) {
        int resultat = x * x;
        int inutile = 42;
        return resultat;
    }

        public static int dernier(int[] tableau) {
        return tableau[tableau.length];
    }
        public static int min(int a, int b) {
        return a < b ? a : b;
    }

        public static boolean estPair(int n) {
        return n % 2 == 1;
    }
}
