package fr.eriniumgroup.space.core.blueprint;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Une construction : une boîte de blocs, avec les données de ses blocs, ses entités et ses ancres. Valeur immuable, qui se
 * vérifie toute seule : un plan qui existe est cohérent, d'où qu'il vienne (capture, fichier, mod).
 *
 * <p><b>Les blocs.</b> Chaque place de la boîte porte l'indice d'un état dans la palette, dans l'ordre
 * {@code x + sizeX * (z + sizeZ * y)}. Un état est un texte ({@code minecraft:oak_stairs[facing=north,half=bottom]}) que
 * ce paquet ne lit pas. L'état {@link #VOID}, toujours le premier de la palette, dit « ici le plan ne pose rien » : une
 * place laissée de côté par la capture, que la pose ne touchera pas, à ne pas confondre avec de l'air, qui est posé.
 *
 * @param sizeX     largeur, en blocs (au moins 1)
 * @param sizeY     hauteur
 * @param sizeZ     profondeur
 * @param palette   les états, sans doublon, {@link #VOID} en premier ; au plus {@value #MAX_PALETTE}
 * @param blocks    l'indice dans la palette de chaque place (compté sans signe : 0 à 65 535) ; copié
 * @param blockData les données des blocs qui en ont, par place croissante, jamais sur une place {@link #VOID}
 * @param entities  les entités
 * @param anchors   les repères nommés, chacun sur un bloc du plan ({@code [x, y, z]})
 * @param dataVersion la version des données de Minecraft qui ont écrit les blocs, 0 si elle est inconnue ; sert à les
 *                  convertir en les relisant
 * @param meta      ce que l'auteur du plan en dit (nom, auteur, date…), clés et valeurs de texte
 */
public record Blueprint(int sizeX, int sizeY, int sizeZ, List<String> palette, short[] blocks, List<BlockData> blockData,
        List<EntityData> entities, Map<String, int[]> anchors, int dataVersion, Map<String, String> meta) {
    /** L'état d'une place que le plan laisse telle qu'elle est dans le monde. */
    public static final String VOID = "eriniumspace:void";
    /** Le plus de places qu'un plan contient, quoi qu'un réglage permette : un tableau de {@code short} en tient deux octets chacune. */
    public static final long MAX_VOLUME = 1L << 26;
    /** Le plus d'états différents dans une palette. */
    public static final int MAX_PALETTE = 65_536;
    /** La plus longue écriture d'un état, en caractères. */
    public static final int MAX_STATE = 1024;
    /** Le plus d'octets de données d'un bloc ou d'une entité. */
    public static final int MAX_NBT = 1 << 20;
    /** Le plus d'entités d'un plan. */
    public static final int MAX_ENTITIES = 100_000;
    /** Le plus d'ancres d'un plan. */
    public static final int MAX_ANCHORS = 1024;
    /** La plus longue ancre ou clé de {@code meta}, en caractères. */
    public static final int MAX_KEY = 128;
    /** Le plus d'entrées de {@code meta}. */
    public static final int MAX_META = 256;
    /** La plus longue valeur de {@code meta}, en caractères. */
    public static final int MAX_VALUE = 4096;

    /**
     * Vérifie le plan et en garde une copie.
     *
     * @param sizeX     largeur
     * @param sizeY     hauteur
     * @param sizeZ     profondeur
     * @param palette   les états
     * @param blocks    l'indice de chaque place
     * @param blockData les données des blocs
     * @param entities  les entités
     * @param anchors   les repères nommés
     * @param dataVersion la version des données de Minecraft
     * @param meta      ce que l'auteur en dit
     * @throws IllegalArgumentException si une taille est nulle ou négative, si le volume dépasse {@link #MAX_VOLUME}, si
     *                                  la palette a un doublon, une entrée vide ou trop longue, ou ne commence pas par
     *                                  {@link #VOID}, si un indice sort de la palette, si des données sont sur une place
     *                                  vide ou dans le désordre, si une entité ou une ancre sort du plan, ou si une limite
     *                                  de ce type est dépassée
     */
    public Blueprint {
        long volume = checkSize(sizeX, sizeY, sizeZ);
        Objects.requireNonNull(palette, "palette");
        Objects.requireNonNull(blocks, "blocks");
        Objects.requireNonNull(blockData, "blockData");
        Objects.requireNonNull(entities, "entities");
        Objects.requireNonNull(anchors, "anchors");
        Objects.requireNonNull(meta, "meta");
        if (dataVersion < 0) {
            throw new IllegalArgumentException("the data version is not negative, got " + dataVersion);
        }
        if (palette.isEmpty() || !VOID.equals(palette.get(0))) {
            throw new IllegalArgumentException("the palette starts with " + VOID);
        }
        if (palette.size() > MAX_PALETTE) {
            throw new IllegalArgumentException("a palette of " + palette.size() + " states, at most " + MAX_PALETTE);
        }
        Map<String, Integer> seen = new HashMap<>();
        for (int i = 0; i < palette.size(); i++) {
            String state = Objects.requireNonNull(palette.get(i), "a palette state");
            checkText(state, MAX_STATE, "a state");
            if (seen.put(state, i) != null) {
                throw new IllegalArgumentException("the state " + state + " is in the palette twice");
            }
        }
        if (blocks.length != volume) {
            throw new IllegalArgumentException("a plan of " + sizeX + " x " + sizeY + " x " + sizeZ + " has " + volume
                    + " places, not " + blocks.length);
        }
        int states = palette.size();
        for (short block : blocks) {
            if ((block & 0xFFFF) >= states) {
                throw new IllegalArgumentException("a place holds state " + (block & 0xFFFF) + ", the palette has " + states);
            }
        }
        int last = -1;
        for (BlockData data : blockData) {
            Objects.requireNonNull(data, "block data");
            if (data.index() <= last) {
                throw new IllegalArgumentException("block data must come by increasing place, " + data.index()
                        + " follows " + last);
            }
            if (data.index() >= volume) {
                throw new IllegalArgumentException("block data at place " + data.index() + ", the plan has " + volume);
            }
            if ((blocks[data.index()] & 0xFFFF) == 0) {
                throw new IllegalArgumentException("block data on place " + data.index() + ", where the plan lays nothing");
            }
            last = data.index();
        }
        if (entities.size() > MAX_ENTITIES) {
            throw new IllegalArgumentException(entities.size() + " entities, at most " + MAX_ENTITIES);
        }
        for (EntityData entity : entities) {
            Objects.requireNonNull(entity, "an entity");
            if (!within(entity.x(), sizeX) || !within(entity.y(), sizeY) || !within(entity.z(), sizeZ)) {
                throw new IllegalArgumentException("an entity at " + entity.x() + ", " + entity.y() + ", " + entity.z()
                        + " is out of a plan of " + sizeX + " x " + sizeY + " x " + sizeZ);
            }
        }
        if (anchors.size() > MAX_ANCHORS) {
            throw new IllegalArgumentException(anchors.size() + " anchors, at most " + MAX_ANCHORS);
        }
        Map<String, int[]> keptAnchors = new TreeMap<>();
        for (Map.Entry<String, int[]> anchor : anchors.entrySet()) {
            String name = Objects.requireNonNull(anchor.getKey(), "an anchor name");
            checkText(name, MAX_KEY, "an anchor name");
            int[] at = Objects.requireNonNull(anchor.getValue(), "an anchor");
            if (at.length != 3 || at[0] < 0 || at[0] >= sizeX || at[1] < 0 || at[1] >= sizeY || at[2] < 0
                    || at[2] >= sizeZ) {
                throw new IllegalArgumentException("the anchor " + name + " is not on a block of the plan: "
                        + Arrays.toString(at));
            }
            keptAnchors.put(name, at.clone());
        }
        if (meta.size() > MAX_META) {
            throw new IllegalArgumentException(meta.size() + " meta entries, at most " + MAX_META);
        }
        Map<String, String> keptMeta = new TreeMap<>();
        for (Map.Entry<String, String> entry : meta.entrySet()) {
            String key = Objects.requireNonNull(entry.getKey(), "a meta key");
            String value = Objects.requireNonNull(entry.getValue(), "a meta value");
            checkText(key, MAX_KEY, "a meta key");
            if (value.length() > MAX_VALUE) {
                throw new IllegalArgumentException("a meta value of " + value.length() + " characters, at most " + MAX_VALUE);
            }
            keptMeta.put(key, value);
        }
        palette = List.copyOf(palette);
        blocks = blocks.clone();
        blockData = List.copyOf(blockData);
        entities = List.copyOf(entities);
        anchors = Collections.unmodifiableMap(keptAnchors);
        meta = Collections.unmodifiableMap(keptMeta);
    }

    /** Vrai si cette coordonnée est dans [0, taille] ; les bords comptent : une entité peut être sur la face haute. */
    private static boolean within(double at, int size) {
        return at >= 0 && at <= size;
    }

    private static void checkText(String text, int max, String what) {
        if (text.isEmpty() || text.length() > max) {
            throw new IllegalArgumentException(what + " is 1 to " + max + " characters, got " + text.length());
        }
        for (int i = 0; i < text.length(); i++) {
            if (Character.isISOControl(text.charAt(i))) {
                throw new IllegalArgumentException(what + " holds a control character");
            }
        }
    }

    /**
     * Vérifie une taille sans allouer ni déborder.
     *
     * @return le volume
     */
    private static long checkSize(int sizeX, int sizeY, int sizeZ) {
        if (sizeX < 1 || sizeY < 1 || sizeZ < 1) {
            throw new IllegalArgumentException("a plan has at least 1 block each way, got " + sizeX + " x " + sizeY + " x "
                    + sizeZ);
        }
        // Deux entiers de 31 bits tiennent dans un long ; le troisième n'est multiplié qu'une fois le premier produit borné.
        long plane = (long) sizeX * sizeY;
        if (plane > MAX_VOLUME || plane * sizeZ > MAX_VOLUME) {
            throw new IllegalArgumentException("a plan of " + sizeX + " x " + sizeY + " x " + sizeZ + " blocks, at most "
                    + MAX_VOLUME + " places");
        }
        return plane * sizeZ;
    }

    /**
     * {@return le volume d'un plan de cette taille}
     *
     * @param sizeX largeur
     * @param sizeY hauteur
     * @param sizeZ profondeur
     * @throws IllegalArgumentException si une taille n'est pas d'au moins 1 ou si le volume dépasse {@link #MAX_VOLUME}
     */
    public static long volumeOf(int sizeX, int sizeY, int sizeZ) {
        return checkSize(sizeX, sizeY, sizeZ);
    }

    /**
     * {@return un constructeur de plan de cette taille}
     *
     * @param sizeX largeur
     * @param sizeY hauteur
     * @param sizeZ profondeur
     * @throws IllegalArgumentException si la taille ne convient pas ({@link #volumeOf})
     */
    public static Builder builder(int sizeX, int sizeY, int sizeZ) {
        return new Builder(sizeX, sizeY, sizeZ);
    }

    /**
     * {@return la place d'un bloc dans l'ordre du plan} {@code x + sizeX * (z + sizeZ * y)}
     *
     * @param x x dans le plan
     * @param y y dans le plan
     * @param z z dans le plan
     * @throws IllegalArgumentException si la place est hors du plan
     */
    public int index(int x, int y, int z) {
        if (x < 0 || x >= sizeX || y < 0 || y >= sizeY || z < 0 || z >= sizeZ) {
            throw new IllegalArgumentException("(" + x + ", " + y + ", " + z + ") is outside a plan of " + sizeX + " x "
                    + sizeY + " x " + sizeZ);
        }
        return x + sizeX * (z + sizeZ * y);
    }

    /** {@return le nombre de places} */
    public long volume() {
        return (long) sizeX * sizeY * sizeZ;
    }

    /**
     * {@return l'état de cette place, {@link #VOID} si le plan n'y pose rien}
     *
     * @param x x dans le plan
     * @param y y dans le plan
     * @param z z dans le plan
     * @throws IllegalArgumentException si la place est hors du plan
     */
    public String stateAt(int x, int y, int z) {
        return palette.get(blocks[index(x, y, z)] & 0xFFFF);
    }

    /**
     * {@return les données du bloc de cette place, ou {@code null} s'il n'en a pas}
     *
     * @param x x dans le plan
     * @param y y dans le plan
     * @param z z dans le plan
     * @throws IllegalArgumentException si la place est hors du plan
     */
    public byte[] dataAt(int x, int y, int z) {
        int index = index(x, y, z);
        int low = 0;
        int high = blockData.size() - 1;
        while (low <= high) {
            int middle = (low + high) >>> 1;
            int found = blockData.get(middle).index();
            if (found < index) {
                low = middle + 1;
            } else if (found > index) {
                high = middle - 1;
            } else {
                return blockData.get(middle).nbt();
            }
        }
        return null;
    }

    /** {@return une copie de l'indice dans la palette de chaque place} */
    @Override
    public short[] blocks() {
        return blocks.clone();
    }

    /** {@return les ancres, chacune avec sa propre copie de sa place} */
    @Override
    public Map<String, int[]> anchors() {
        Map<String, int[]> copy = new LinkedHashMap<>();
        anchors.forEach((name, at) -> copy.put(name, at.clone()));
        return Collections.unmodifiableMap(copy);
    }

    /**
     * {@return la place de cette ancre, {@code null} si le plan n'en a pas de ce nom}
     *
     * @param name son nom
     */
    public int[] anchor(String name) {
        int[] at = anchors.get(name);
        return at == null ? null : at.clone();
    }

    /**
     * {@return le nombre de places où le plan pose un bloc} Ni {@link #VOID} ni air ({@code minecraft:air},
     * {@code minecraft:cave_air}, {@code minecraft:void_air}).
     */
    public int blockCount() {
        boolean[] solid = new boolean[palette.size()];
        for (int i = 0; i < solid.length; i++) {
            String state = palette.get(i);
            solid[i] = i != 0 && !isAir(state);
        }
        int count = 0;
        for (short block : blocks) {
            if (solid[block & 0xFFFF]) {
                count++;
            }
        }
        return count;
    }

    /**
     * {@return vrai si cet état est de l'air, avec ou sans propriétés}
     *
     * @param state l'état
     */
    public static boolean isAir(String state) {
        int end = state.indexOf('[');
        String name = end < 0 ? state : state.substring(0, end);
        return name.equals("minecraft:air") || name.equals("minecraft:cave_air") || name.equals("minecraft:void_air");
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof Blueprint that)) {
            return false;
        }
        if (sizeX != that.sizeX || sizeY != that.sizeY || sizeZ != that.sizeZ || dataVersion != that.dataVersion
                || !palette.equals(that.palette) || !Arrays.equals(blocks, that.blocks)
                || !blockData.equals(that.blockData) || !entities.equals(that.entities) || !meta.equals(that.meta)
                || anchors.size() != that.anchors.size()) {
            return false;
        }
        for (Map.Entry<String, int[]> anchor : anchors.entrySet()) {
            if (!Arrays.equals(anchor.getValue(), that.anchors.get(anchor.getKey()))) {
                return false;
            }
        }
        return true;
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(sizeX, sizeY, sizeZ, palette, blockData, entities, dataVersion, meta);
        result = 31 * result + Arrays.hashCode(blocks);
        for (Map.Entry<String, int[]> anchor : anchors.entrySet()) {
            result += anchor.getKey().hashCode() ^ Arrays.hashCode(anchor.getValue());
        }
        return result;
    }

    @Override
    public String toString() {
        return "Blueprint[" + sizeX + " x " + sizeY + " x " + sizeZ + ", " + palette.size() + " states, "
                + blockData.size() + " block data, " + entities.size() + " entities, " + anchors.size() + " anchors]";
    }

    /** Construit un plan place par place. Les places non dites restent {@link Blueprint#VOID}. */
    public static final class Builder {
        private final int sizeX;
        private final int sizeY;
        private final int sizeZ;
        private final short[] blocks;
        private final Map<String, Integer> palette = new LinkedHashMap<>();
        private final TreeMap<Integer, byte[]> data = new TreeMap<>();
        private final List<EntityData> entities = new ArrayList<>();
        private final Map<String, int[]> anchors = new LinkedHashMap<>();
        private final Map<String, String> meta = new LinkedHashMap<>();
        private int dataVersion;

        private Builder(int sizeX, int sizeY, int sizeZ) {
            this.blocks = new short[(int) checkSize(sizeX, sizeY, sizeZ)];
            this.sizeX = sizeX;
            this.sizeY = sizeY;
            this.sizeZ = sizeZ;
            palette.put(VOID, 0);
        }

        private int index(int x, int y, int z) {
            if (x < 0 || x >= sizeX || y < 0 || y >= sizeY || z < 0 || z >= sizeZ) {
                throw new IllegalArgumentException("(" + x + ", " + y + ", " + z + ") is outside a plan of " + sizeX + " x "
                        + sizeY + " x " + sizeZ);
            }
            return x + sizeX * (z + sizeZ * y);
        }

        /**
         * {@return ce constructeur} Pose cet état à cette place ; {@link Blueprint#VOID} la laisse de côté (et retire ses
         * données).
         *
         * @param x     x dans le plan
         * @param y     y dans le plan
         * @param z     z dans le plan
         * @param state l'état, dans l'écriture du jeu
         * @throws IllegalArgumentException si la place est hors du plan, si l'état n'est pas un texte acceptable ou si la
         *                                  palette est pleine
         */
        public Builder block(int x, int y, int z, String state) {
            int index = index(x, y, z);
            Objects.requireNonNull(state, "state");
            Integer known = palette.get(state);
            if (known == null) {
                checkText(state, MAX_STATE, "a state");
                if (palette.size() >= MAX_PALETTE) {
                    throw new IllegalArgumentException("a palette of at most " + MAX_PALETTE + " states");
                }
                known = palette.size();
                palette.put(state, known);
            }
            blocks[index] = (short) known.intValue();
            if (known == 0) {
                data.remove(index);
            }
            return this;
        }

        /**
         * {@return ce constructeur} Donne ses données au bloc de cette place, qui doit être posé ({@link #block}) avant
         * {@link #build}.
         *
         * @param x   x dans le plan
         * @param y   y dans le plan
         * @param z   z dans le plan
         * @param nbt les données
         * @throws IllegalArgumentException si la place est hors du plan ou les données trop longues
         */
        public Builder data(int x, int y, int z, byte[] nbt) {
            int index = index(x, y, z);
            if (Objects.requireNonNull(nbt, "nbt").length > MAX_NBT) {
                throw new IllegalArgumentException("block data of " + nbt.length + " bytes, at most " + MAX_NBT);
            }
            data.put(index, nbt.clone());
            return this;
        }

        /**
         * {@return ce constructeur} Ajoute une entité.
         *
         * @param x   sa place en x, en blocs depuis le coin du plan
         * @param y   sa place en y
         * @param z   sa place en z
         * @param nbt ses données
         * @throws IllegalArgumentException si l'entité est hors du plan, ou s'il y en a déjà trop
         */
        public Builder entity(double x, double y, double z, byte[] nbt) {
            if (entities.size() >= MAX_ENTITIES) {
                throw new IllegalArgumentException("at most " + MAX_ENTITIES + " entities");
            }
            EntityData entity = new EntityData(x, y, z, nbt);
            if (!within(x, sizeX) || !within(y, sizeY) || !within(z, sizeZ)) {
                throw new IllegalArgumentException("an entity at " + x + ", " + y + ", " + z + " is out of a plan of "
                        + sizeX + " x " + sizeY + " x " + sizeZ);
            }
            entities.add(entity);
            return this;
        }

        /**
         * {@return ce constructeur} Nomme une place du plan.
         *
         * @param name le nom
         * @param x    x dans le plan
         * @param y    y dans le plan
         * @param z    z dans le plan
         * @throws IllegalArgumentException si la place est hors du plan ou le nom inacceptable
         */
        public Builder anchor(String name, int x, int y, int z) {
            index(x, y, z);
            checkText(Objects.requireNonNull(name, "name"), MAX_KEY, "an anchor name");
            anchors.put(name, new int[] {x, y, z});
            return this;
        }

        /**
         * {@return ce constructeur} Ajoute ce que l'auteur dit du plan.
         *
         * @param key   la clé
         * @param value la valeur
         */
        public Builder meta(String key, String value) {
            meta.put(Objects.requireNonNull(key, "key"), Objects.requireNonNull(value, "value"));
            return this;
        }

        /**
         * {@return ce constructeur}
         *
         * @param version la version des données de Minecraft qui ont écrit les blocs
         */
        public Builder dataVersion(int version) {
            this.dataVersion = version;
            return this;
        }

        /**
         * {@return le plan}
         *
         * @throws IllegalArgumentException si une donnée est sur une place où rien n'est posé, ou si une limite est dépassée
         */
        public Blueprint build() {
            List<BlockData> list = new ArrayList<>(data.size());
            data.forEach((index, nbt) -> list.add(new BlockData(index, nbt)));
            return new Blueprint(sizeX, sizeY, sizeZ, new ArrayList<>(palette.keySet()), blocks, list, entities, anchors,
                    dataVersion, meta);
        }
    }
}
