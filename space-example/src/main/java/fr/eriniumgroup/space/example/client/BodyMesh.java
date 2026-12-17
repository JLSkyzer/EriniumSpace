package fr.eriniumgroup.space.example.client;

import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.example.common.Looks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Sphère unité triangulée (icosaèdre subdivisé) colorée par un bruit propre à l'astre : la « texture » est calculée,
 * aucune image n'est livrée. Les triangles tournent dans le sens direct vus de dehors.
 */
final class BodyMesh {
    /** {@code positions} et {@code colors} : trois valeurs par sommet ; {@code triangles} : trois sommets chacun. */
    final float[] positions;
    final float[] colors;
    final int[] triangles;

    private BodyMesh(float[] positions, float[] colors, int[] triangles) {
        this.positions = positions;
        this.colors = colors;
        this.triangles = triangles;
    }

    static BodyMesh of(Body body, int subdivisions) {
        List<float[]> vertices = new ArrayList<>();
        float phi = (float) ((1 + Math.sqrt(5)) / 2);
        float[][] base = {{-1, phi, 0}, {1, phi, 0}, {-1, -phi, 0}, {1, -phi, 0}, {0, -1, phi}, {0, 1, phi},
                {0, -1, -phi}, {0, 1, -phi}, {phi, 0, -1}, {phi, 0, 1}, {-phi, 0, -1}, {-phi, 0, 1}};
        for (float[] vertex : base) {
            vertices.add(normalize(vertex[0], vertex[1], vertex[2]));
        }
        int[] faces = {0, 11, 5, 0, 5, 1, 0, 1, 7, 0, 7, 10, 0, 10, 11, 1, 5, 9, 5, 11, 4, 11, 10, 2, 10, 7, 6,
                7, 1, 8, 3, 9, 4, 3, 4, 2, 3, 2, 6, 3, 6, 8, 3, 8, 9, 4, 9, 5, 2, 4, 11, 6, 2, 10, 8, 6, 7, 9, 8, 1};
        for (int level = 0; level < subdivisions; level++) {
            Map<Long, Integer> middles = new HashMap<>();
            int[] finer = new int[faces.length * 4];
            for (int i = 0, o = 0; i < faces.length; i += 3) {
                int a = faces[i];
                int b = faces[i + 1];
                int c = faces[i + 2];
                int ab = middle(vertices, middles, a, b);
                int bc = middle(vertices, middles, b, c);
                int ca = middle(vertices, middles, c, a);
                for (int index : new int[] {a, ab, ca, b, bc, ab, c, ca, bc, ab, bc, ca}) {
                    finer[o++] = index;
                }
            }
            faces = finer;
        }
        float[] positions = new float[vertices.size() * 3];
        float[] colors = new float[vertices.size() * 3];
        int seed = body.id().toString().hashCode();
        for (int i = 0; i < vertices.size(); i++) {
            float[] v = vertices.get(i);
            System.arraycopy(v, 0, positions, i * 3, 3);
            color(body, seed, v, colors, i * 3);
        }
        return new BodyMesh(positions, colors, faces);
    }

    /** Deux teintes réparties par le bruit, des calottes claires sous atmosphère, des cratères sans. */
    private static void color(Body body, int seed, float[] v, float[] out, int at) {
        double land = fractal(seed, v[0] * 2.2, v[1] * 2.2, v[2] * 2.2);
        double grain = fractal(seed ^ 0x5f3759df, v[0] * 7, v[1] * 7, v[2] * 7);
        Looks.Colors looks = Looks.colors(body);
        int color = land > 0.54 ? looks.secondary() : looks.main();
        double shade = 0.82 + 0.36 * grain;
        boolean air = Looks.hasAir(body);
        if (air && Math.abs(v[1]) + (grain - 0.5) * 0.15 > 0.86) {
            color = 0xeef2f8;
        } else if (!air && fractal(seed ^ 0x1234567, v[0] * 4.5, v[1] * 4.5, v[2] * 4.5) > 0.66) {
            shade *= 0.68;
        }
        out[at] = (float) Math.min(1, ((color >> 16) & 0xff) / 255.0 * shade);
        out[at + 1] = (float) Math.min(1, ((color >> 8) & 0xff) / 255.0 * shade);
        out[at + 2] = (float) Math.min(1, (color & 0xff) / 255.0 * shade);
    }

    private static int middle(List<float[]> vertices, Map<Long, Integer> cache, int a, int b) {
        long key = (long) Math.min(a, b) << 32 | Math.max(a, b);
        return cache.computeIfAbsent(key, k -> {
            float[] p = vertices.get(a);
            float[] q = vertices.get(b);
            vertices.add(normalize(p[0] + q[0], p[1] + q[1], p[2] + q[2]));
            return vertices.size() - 1;
        });
    }

    private static float[] normalize(float x, float y, float z) {
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        return new float[] {x / length, y / length, z / length};
    }

    /** Bruit de valeur à trois octaves, dans [0, 1]. */
    private static double fractal(int seed, double x, double y, double z) {
        double total = 0;
        double weight = 0.5714;
        double scale = 1;
        for (int octave = 0; octave < 3; octave++) {
            total += weight * noise(seed + octave, x * scale, y * scale, z * scale);
            weight /= 2;
            scale *= 2.1;
        }
        return total;
    }

    private static double noise(int seed, double x, double y, double z) {
        int ix = (int) Math.floor(x);
        int iy = (int) Math.floor(y);
        int iz = (int) Math.floor(z);
        double fx = smooth(x - ix);
        double fy = smooth(y - iy);
        double fz = smooth(z - iz);
        double result = 0;
        for (int corner = 0; corner < 8; corner++) {
            int dx = corner & 1;
            int dy = corner >> 1 & 1;
            int dz = corner >> 2;
            double weight = (dx == 1 ? fx : 1 - fx) * (dy == 1 ? fy : 1 - fy) * (dz == 1 ? fz : 1 - fz);
            result += weight * value(seed, ix + dx, iy + dy, iz + dz);
        }
        return result;
    }

    private static double smooth(double t) {
        return t * t * (3 - 2 * t);
    }

    private static double value(int seed, int x, int y, int z) {
        int h = seed * 374761393 + x * 668265263 + y * 1274126177 + z * 1103515245;
        h = (h ^ h >>> 13) * 1274126177;
        return ((h ^ h >>> 16) & 0xffff) / 65535.0;
    }
}
