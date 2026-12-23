package org.Cry_Legende.sHMoney;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Les objets d'une ligne de vente ou d'achat : un par objet différent (matière et nom donné), avec sa quantité et son prix.
 * Gardés dans la ligne du journal sous une forme courte (une vingtaine d'octets par objet) et effacés avec elle.
 */
final class Objets {

    /** Objets différents gardés par ligne ; les suivants sont comptés ensemble. */
    static final int MAX = 44;
    private static final int VERSION = 1;

    /** Un objet vendu ou acheté : sa matière (« oak_log »), son nom s'il en a un (codes &amp;), sa quantité, son prix. */
    record Objet(String matiere, String nom, long quantite, double montant) {

        /** Vrai pour l'entrée qui réunit les objets au-delà de {@link #MAX}. */
        boolean autres() {
            return matiere.isEmpty();
        }

        private Objet plus(Objet o) {
            return new Objet(matiere, nom, quantite + o.quantite, montant + o.montant);
        }
    }

    private final Map<String, Objet> parObjet = new LinkedHashMap<>();
    private double montant;

    void ajouter(String matiere, String nom, long quantite, double prix) {
        montant += prix;
        String cle = matiere + '\n' + nom;
        boolean autres = !parObjet.containsKey(cle) && parObjet.size() >= MAX;
        parObjet.merge(autres ? "" : cle, new Objet(autres ? "" : matiere, autres ? "" : nom, quantite, prix), Objet::plus);
    }

    /** La somme des prix notés. */
    double montant() {
        return montant;
    }

    /** Les objets, du plus gros montant au plus petit, puis ceux qui sont comptés ensemble. */
    List<Objet> liste() {
        List<Objet> l = new ArrayList<>(parObjet.values());
        l.sort(Comparator.comparing(Objet::autres).thenComparing(Comparator.comparingDouble(Objet::montant).reversed()));
        return l;
    }

    byte[] encoder() {
        ByteArrayOutputStream octets = new ByteArrayOutputStream(24 * parObjet.size() + 2);
        try (DataOutputStream d = new DataOutputStream(octets)) {
            d.writeByte(VERSION);
            List<Objet> l = liste();
            entier(d, l.size());
            for (Objet o : l) {
                d.writeUTF(o.matiere());
                d.writeUTF(o.nom());
                entier(d, o.quantite());
                entier(d, Math.max(0, Math.round(o.montant() * 100)));
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return octets.toByteArray();
    }

    /** Relit ce qu'{@link #encoder} a écrit. */
    static List<Objet> decoder(byte[] octets) {
        List<Objet> l = new ArrayList<>();
        try (DataInputStream d = new DataInputStream(new ByteArrayInputStream(octets))) {
            int version = d.readUnsignedByte();
            if (version != VERSION) {
                throw new IllegalArgumentException("version " + version + " inconnue");
            }
            long n = entier(d);
            for (long i = 0; i < n; i++) {
                l.add(new Objet(d.readUTF(), d.readUTF(), entier(d), entier(d) / 100.0));
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("détail tronqué", e);
        }
        return l;
    }

    /** Un entier positif sur 1 à 9 octets, les petits nombres au plus court. */
    private static void entier(DataOutputStream d, long v) throws IOException {
        long reste = v;
        while ((reste & ~0x7FL) != 0) {
            d.writeByte((int) (reste & 0x7F | 0x80));
            reste >>>= 7;
        }
        d.writeByte((int) reste);
    }

    private static long entier(DataInputStream d) throws IOException {
        long v = 0;
        for (int decalage = 0; decalage < 64; decalage += 7) {
            int b = d.readUnsignedByte();
            v |= (long) (b & 0x7F) << decalage;
            if ((b & 0x80) == 0) {
                return v;
            }
        }
        throw new IOException("entier trop long");
    }
}
