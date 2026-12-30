package com.fk2play.protocol;

/** Evenements remontes par la session (appeles depuis le thread de lecture USB). */
public interface DongleListener {
    /** phoneType : 3 = CarPlay, 4 = Android Auto, 1 = Android mirror, 5 = iPhone mirror. */
    void onPhoneConnected(int phoneType, boolean wireless);

    void onPhoneDisconnected();

    /**
     * Negociation CarPlay refusee (phase 13). areaRewritten : la session vient de demander au dongle
     * de remettre sa zone d'ecran a la taille demandee (une fois par session). Il faut rebrancher le
     * dongle ensuite : la reparation n'a ete verifiee qu'apres son redemarrage.
     */
    void onScreenRejected(int width, int height, boolean areaRewritten);

    /** Trame H.264 Annex-B (data[off..off+len]). */
    void onVideo(int width, int height, byte[] data, int off, int len);

    /**
     * PCM 16 bits little-endian. audioType : 1 = flux principal (musique, appel),
     * 2 et plus = flux annexes joues en meme temps (alertes, guidage, Siri).
     */
    void onAudio(int audioType, int decodeType, byte[] data, int off, int len);

    /** Commande audio (debut/fin media, appel, Siri, navigation...). */
    void onAudioCommand(int command);

    void onStatus(String message);

    void onError(Exception e);
}
