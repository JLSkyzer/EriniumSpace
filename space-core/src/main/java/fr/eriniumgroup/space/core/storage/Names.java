package fr.eriniumgroup.space.core.storage;

/** Noms de fichiers sûrs et réversibles : rien ne sort du dossier, rien ne heurte un nom réservé de Windows. */
final class Names {
    private Names() {
    }

    static String encode(String name) {
        StringBuilder out = new StringBuilder();
        for (char c : name.toCharArray()) {
            if (c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_' || c == '-') {
                out.append(c);
            } else {
                out.append('~').append(String.format("%04x", (int) c));
            }
        }
        return out.toString();
    }

    static String decode(String encoded) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < encoded.length(); i++) {
            char c = encoded.charAt(i);
            if (c == '~') {
                out.append((char) Integer.parseInt(encoded.substring(i + 1, i + 5), 16));
                i += 4;
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }
}
