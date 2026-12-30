package fr.eriniumgroup.space.example.film;

import com.mojang.blaze3d.platform.NativeImage;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/** Enregistre les images du jeu à cadence fixe, avec une légende, sur des fils à part. */
final class Film {
    static final int RATE = 30;

    /**
     * Ce qu'un scénario compose sur chaque image avant la légende, ou {@code null} : appelé sur le fil de rendu au moment
     * de la prise, il rend (ou {@code null}) la composition faite ensuite sur un fil d'écriture.
     */
    static volatile Supplier<UnaryOperator<BufferedImage>> overlay;

    private final File folder;
    private final ThreadPoolExecutor writers = new ThreadPoolExecutor(6, 6, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(48), new ThreadPoolExecutor.CallerRunsPolicy());
    private int frames;
    /** Instant du dernier appel, et durée filmée en nanosecondes (les images en retard sont comptées dedans). */
    private long last = -1;
    private double virtual;

    Film(File folder) {
        this.folder = folder;
        folder.mkdirs();
    }

    /**
     * À appeler à la fin de chaque image rendue tant qu'on filme.
     *
     * @param readout relevé en haut à gauche, une ligne par {@code \n} ; vide pour aucun
     * @param speed accélération : la vidéo avance de {@code speed} secondes réelles par seconde filmée
     */
    void capture(String caption, String readout, double speed) {
        long now = System.nanoTime();
        if (last < 0) {
            last = now;
        }
        virtual += (now - last) / speed;
        last = now;
        int due = (int) (virtual * RATE / 1_000_000_000L) + 1;
        if (due <= frames) {
            return;
        }
        int width;
        int height;
        int[] pixels;
        try (NativeImage image = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            width = image.getWidth();
            height = image.getHeight();
            pixels = image.makePixelArray();
        }
        // Une image en retard est répétée : la vidéo garde la durée réelle.
        int first = frames;
        frames = due;
        UnaryOperator<BufferedImage> painter = overlay == null ? null : overlay.get();
        writers.execute(() -> write(pixels, width, height, painter, caption, readout, first, due));
    }

    /** Suspend la prise d'images ; la reprise ne comble pas le trou. */
    void pause() {
        last = -1;
        virtual = frames * 1_000_000_000.0 / RATE;
    }

    void resume() {
        last = System.nanoTime();
    }

    private void write(int[] pixels, int width, int height, UnaryOperator<BufferedImage> painter, String caption,
            String readout, int from, int to) {
        BufferedImage taken = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        taken.setRGB(0, 0, width, height, pixels, 0, width);
        BufferedImage image = painter == null ? taken : painter.apply(taken);
        if (!caption.isEmpty()) {
            Graphics2D g = image.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, height / 32));
            int textWidth = g.getFontMetrics().stringWidth(caption);
            int x = (width - textWidth) / 2;
            int y = height - height / 16;
            g.setColor(new Color(0, 0, 0, 170));
            g.fillRoundRect(x - 16, y - g.getFontMetrics().getAscent() - 8, textWidth + 32,
                    g.getFontMetrics().getHeight() + 16, 14, 14);
            g.setColor(Color.WHITE);
            g.drawString(caption, x, y);
            g.dispose();
        }
        if (!readout.isEmpty()) {
            panel(image, readout.split("\n"), height);
        }
        try {
            for (int i = from; i < to; i++) {
                ImageIO.write(image, "png", new File(folder, String.format("f%05d.png", i)));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Le relevé, en haut à gauche : ce que le serveur mesure, pour qui ne lit pas le jeu. */
    private static void panel(BufferedImage image, String[] lines, int height) {
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, height / 34));
        int step = g.getFontMetrics().getHeight();
        int width = 0;
        for (String line : lines) {
            width = Math.max(width, g.getFontMetrics().stringWidth(line));
        }
        int x = height / 40;
        int y = height / 40;
        g.setColor(new Color(0, 0, 0, 170));
        g.fillRoundRect(x, y, width + 28, step * lines.length + 14, 14, 14);
        g.setColor(new Color(255, 224, 130));
        for (int i = 0; i < lines.length; i++) {
            g.drawString(lines[i], x + 14, y + 7 + g.getFontMetrics().getAscent() + i * step);
        }
        g.dispose();
    }

    int frames() {
        return frames;
    }

    int finish() throws InterruptedException {
        writers.shutdown();
        writers.awaitTermination(5, TimeUnit.MINUTES);
        return frames;
    }
}
