package fr.eriniumgroup.space.core.meteors;

/**
 * La masse qu'un corps perd en brûlant dans un air : une part du travail de la traînée arrache de la matière.
 * Dans le vide, rien ne brûle.
 *
 * <p>Le travail compté est celui que la traînée fait vraiment pendant le pas, avec le freinage de
 * {@link Trajectory} : {@code dm = -k·m·v·dv}, soit {@code m' = m·exp(-k(v² - v'²)/2)}. Un corps très rapide freiné dans
 * le pas ne brûle donc jamais plus que l'énergie qu'il avait à perdre.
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
        double braking = 0.5 * Math.max(0, airDensity) * Math.max(0, dragArea) / mass;
        double after = v / (1 + braking * v * Math.max(0, seconds));
        double burnt = Math.max(0, kgPerJoule) * 0.5 * (v - after) * (v + after);
        if (Double.isNaN(burnt)) {
            return mass;
        }
        return mass * Math.exp(-Math.max(0, burnt));
    }
}
