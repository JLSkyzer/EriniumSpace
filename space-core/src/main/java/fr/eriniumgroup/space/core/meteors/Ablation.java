package fr.eriniumgroup.space.core.meteors;

/**
 * La masse qu'un corps perd en brûlant dans un air : une part du travail de la traînée arrache de la matière.
 * Dans le vide, rien ne brûle.
 */
public final class Ablation {
    private Ablation() {
    }

    /**
     * {@return la masse qui reste après {@code seconds}, jamais négative}
     *
     * @param mass        la masse, en kg
     * @param speed       la vitesse, en m/s
     * @param airDensity  la densité de l'air, en kg/m³
     * @param dragArea    la surface de traînée, coefficient compris, en m²
     * @param kgPerJoule  les kilogrammes arrachés par joule du travail de la traînée
     * @param seconds     la durée
     */
    public static double massAfter(double mass, double speed, double airDensity, double dragArea, double kgPerJoule,
            double seconds) {
        if (!(mass > 0)) {
            return 0;
        }
        double v = Math.abs(speed);
        double power = 0.5 * Math.max(0, airDensity) * Math.max(0, dragArea) * v * v * v;
        double lost = power * Math.max(0, kgPerJoule) * Math.max(0, seconds);
        if (Double.isNaN(lost)) {
            return mass;
        }
        return Math.max(0, mass - lost);
    }
}
