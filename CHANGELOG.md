# Historique des versions

## 3.1-beta2 — 1er janvier 2027 (pour les bêta-testeurs, pas encore essayée en voiture)

Corrections tirées des essais de la 3.1-beta (baliball, Frozen666, jvifdz) :

- **Radio coupée toutes les 15 s** (#5) : si le Honda arrête FK2Play après la sortie de CarPlay, FK2Play
  reste arrêté jusqu'à ce qu'on l'ouvre. Avant, chaque retour du dongle le relançait. Exception : arrêt
  pendant un appel (#13). La raison de cet arrêt reste inconnue ; le journal note maintenant la RAM libre.
- **« Lecture USB échouée » en boucle** (#5, #13) : erreurs comptées au journal ; le dongle est réinitialisé
  après 2 puis 4 erreurs de suite ; après 6, message pour le rebrancher et essais plus espacés.
- **RETOUR** (#5, #13) : met CarPlay en arrière-plan, comme HOME, au lieu de fermer l'écran.
- **Bouton source du volant** (#5) : code -65531 rendu au Honda.
- **Fausse alerte « écran noir »** (#1) : un écran immobile ne fait plus passer au décodeur logiciel, et
  le décodeur matériel est réessayé au retour sur CarPlay. Au retour sur un écran immobile, FK2Play demande
  plusieurs images de suite pour ne plus rester noir.
- **Options de jvifdz**, décochées : micro de l'iPhone (PR #14), RETOUR dans CarPlay (PR #15).

*English*: second beta, not yet tried in a car. FK2Play stays stopped if the Honda kills it after CarPlay
was left (radio cut-outs), USB errors are counted and the dongle is reset, BACK works like HOME, the
steering wheel source button goes back to the Honda, no more false black screen alarm, and two options
by jvifdz (iPhone microphone, BACK inside CarPlay), both off by default.

## 3.1-beta — 30 décembre 2026 (pour les bêta-testeurs, pas encore essayée en voiture)

Contient la 3.1-test (radio Honda, voir plus bas) et les corrections tirées des retours :

- **Touches du volant** (#4, lukasz-800) : quand « Touches musique du volant » est décoché, FK2Play ne
  reprend plus les touches ; le choix de la source revient au Honda. Défaut présent en 3.0.
- **Son haché en roulant** (#1, lukasz-800) : dès que la réserve de son est vide, elle est reconstituée
  (avant : seulement après 500 ms sans aucun son). Nouveau choix de réserve : 600 ms. Le Diagnostic
  « Son » compte les coupures. La cause du retard du son en roulant reste inconnue.
- **Retard de l'image** (#1, #12, #13 ; piste de jvifdz) : réglage Vidéo « Réduire le retard de l'image
  (essai) », sur 0 par défaut. 1 = une image à la fois dans le décodeur ; 2 = pareil, et la dernière image
  est poussée quand l'écran s'arrête. Si l'image se bloque, retour automatique au réglage de la 3.0.
- **Icône « Réglages FK2Play »** (#1, Frozen666) : ouvre bien les réglages quand CarPlay est actif.
- **Dongle refusé, phase 13** (#8) : essai de la PR #9 de Frozen666.
- **Journal** (#13, jvifdz) : « Dernier plantage » et arrêt forcé par le Honda.
- Reprend aussi les PR #10 et #11 de Frozen666.

Mesures du retard sur émulateur Android 4.0.4 (décodeur logiciel, 10 images/s ; pas le Tegra) :
réglage 0 : 814 ms ; 1 : 103 ms ; 2 : 32 ms. Écran qui s'arrête : 2,0 s, 0,24 s et 0,03 s en moyenne.

*English*: beta for testers, not yet tried in a car. Honda radio fix, steering wheel source selection
fixed when the music buttons are unticked, faster recovery after audio gaps, optional trial to reduce the
picture delay (off by default), settings icon fixed, phase 13 fix (PR #9), crash log.

## 3.1-test — 22 décembre 2026 (radio Honda, à valider en voiture)

Issues #5 et #6 : après le passage à la radio, FK2Play revenait par-dessus et la radio se coupait.

- **Son** : FK2Play ne redemande plus le son (focus audio) quand son écran est caché. Si le Honda prend le
  son après la sortie de CarPlay, FK2Play met l'iPhone en pause et ne joue plus rien ; tout reprend au
  retour sur CarPlay. Réglage Audio « Laisser la radio Honda tranquille » (coché).
- **Écran** : si le dongle redémarre alors que l'écran CarPlay avait été quitté, FK2Play reste en
  arrière-plan. Après un arrêt du moteur, une veille ou un démarrage complet : ouverture comme avant.
- **Secours** : réglage Audio « Pause de CarPlay hors de son écran » (décoché).
- **Journal de démarrage** : écran quitté, son pris ou rendu, son laissé au Honda, dongle rebranché.
- *English*: FK2Play no longer grabs the sound while its screen is hidden, pauses the iPhone when the Honda
  radio takes over, and stays in the background if the dongle restarts after you left CarPlay.

## 3.0 — 22 décembre 2026 (version stable)

Réunit les versions d'essai 2.3-test à 3.0-test (détails plus bas), essayées en voiture (Civic Type R FK2, RC3).

- **Vidéo jusqu'à 60 images/s** avec le décodeur matériel du Tegra 3 (réglage Auto, à partir de la
  2e connexion ; 30 images/s avec le décodage logiciel).
- **Son** : plus de coupures pendant une alerte (SMS, photo, guidage) ; la musique baisse puis remonte.
- **Démarrage** : ouverture automatique après un démarrage complet du Honda Connect, iPhone absent
  relancé automatiquement, première image demandée dès la connexion.
- **Écran noir après un double appel** réparé ; **touches du volant** fiables même si le Honda démarre lentement.
- **Diagnostic** : journal de démarrage, réglages actifs, fluidité vidéo, son, tactile, état du Honda Connect.
- Par rapport à la dernière 3.0-test (versionCode 30) : seule la ligne « Réglages » du journal change
  (une case jamais touchée y apparaissait à 0 au lieu de sa valeur par défaut).

Problèmes connus :
- **Radio Honda** (issues #5 et #6, HR-V) : FK2Play peut revenir à l'écran quelques secondes après le
  passage à la radio. En attendant la correction prévue en 3.1, débrancher le dongle pour écouter la radio.
- **HR-V** : les touches piste peuvent envoyer un autre code (-65531, issue #4), pas encore pris en charge.
- **Logo Honda** : après un arrêt, le Honda Connect fait parfois un démarrage complet au lieu de reprendre.
  Sans conséquence constatée ; la cause n'est pas établie et cela peut aussi arriver sans FK2Play.

*English*: up to 60 fps with the hardware decoder, no more audio dropouts during alerts, automatic start
after a full boot, black screen after a second call fixed, reliable steering-wheel buttons, new diagnostics.
Known issues: FK2Play may come back over the Honda radio (#5, #6; fix planned for 3.1, unplug the dongle
meanwhile); HR-V track buttons may use another key code (#4); the Honda Connect sometimes does a full boot
(Honda logo) after a stop.

## 3.0-test — 20 décembre 2026 (première image plus rapide ; candidate à la 3.0)

Contient tout le 2.3-test4, plus :

- **Écran noir au démarrage raccourci** : vu en voiture (2.3-test3), 5,1 s d'écran noir entre la
  connexion de l'iPhone et la première image. Les demandes d'image complète partaient dès
  l'ouverture de l'écran, quand seul le dongle était prêt (15 demandes en 6 s, toutes perdues), et
  la protection « écran noir » n'intervenait qu'au bout de 4 s. Désormais FK2Play relance une série
  rapide de demandes (toutes les 400 ms) **dès que l'iPhone se connecte** et dès que les premières
  images arrivent après un silence.
- **Réglages actifs** (Diagnostic) : la liste complète des réglages en cours (toucher l'entrée),
  avec la version et les images/s réellement demandées. Une ligne résumée est aussi écrite dans le
  journal de démarrage à la connexion du dongle (une fois par lancement, puis à chaque changement).
- **Fluidité vidéo mesurée** (Diagnostic + journal) : images reçues de l'iPhone et images réellement
  affichées (moyenne, meilleures 5 s, pire fenêtre chargée en %), images jetées / sautées, retard
  maximal. Un bilan par séance d'écran CarPlay est écrit dans le journal de démarrage. Sert à vérifier
  que le Tegra tient 60 i/s (versionCode 26, même nom 3.0-test).
- **Correctifs après le premier essai (versionCode 27, même nom 3.0-test)** :
  - le journal dit à chaque connexion pourquoi « Auto » a choisi 30 ou 60 i/s (décodeur matériel
    confirmé, pas encore confirmé, indisponible, ou valeur choisie à la main) ;
  - avec le décodeur matériel, « affichées » était sous-estimé (le Tegra affiche dans son propre
    fil) : le compte vient désormais du compteur du décodeur matériel.
- **Diagnostic de la mise en veille (versionCode 30, même nom 3.0-test)** — vu en voiture le 21 déc. :
  logo Honda après un arrêt de quelques minutes ; le dernier signe de vie montrait CarPlay affiché et
  l'image en cours, sans aucune perte du dongle notée : le Honda s'est éteint avant que l'USB tombe.
  - **État du Honda Connect** (Diagnostic) : lecture chaque seconde de `StateMgrService.getAllState()`
    (méthode découverte par MaKi83 pour OpenDroidAuto, réimplémentée par réflexion) ; chaque champ qui
    change est noté au journal (sourdine pour un champ qui change sans arrêt). But : trouver le signal
    « contact coupé » pour libérer le décodeur matériel avant la veille.
  - Journal écrit immédiatement (`commit()`), 80 lignes gardées, signe de vie toutes les 5 s (au lieu
    de 30) avec le dernier changement du Honda ; au démarrage complet, les 8 dernières lignes d'avant.
- **Affichage immédiat sur le Tegra (versionCode 29, même nom 3.0-test)** — mesures en voiture :
  réaction de l'iPhone 157 ms, mais **403 ms en moyenne (jusqu'à 1,9 s) entre l'arrivée d'une image
  et son affichage** : le décodeur gardait des images en réserve. FK2Play réécrit le SPS H.264
  (bitstream_restriction : max_num_reorder_frames 0, max_dec_frame_buffering = images de référence)
  pour qu'il affiche chaque image tout de suite. Réglage Vidéo « Affichage immédiat (Tegra) »
  (coché). Le journal note le SPS de l'iPhone et la correction appliquée. Tests : 3 variantes de SPS
  relues par FFmpeg, images décodées identiques au pixel près (`test/.../SpsFixerTest`).
  Le réglage « Réserve du dongle » est retiré (150 ms faisait décrocher le dongle) : 300 ms d'office.
- **Délai tactile (versionCode 28, même nom 3.0-test)** — retour voiture : défilement fluide à
  60 i/s mais près d'une seconde entre le toucher et la réaction :
  - file du décodeur matériel portée de 8 à 16 images (même limite de retard, 250 ms) : à 60 i/s,
    8 images ne faisaient que 133 ms et la file était vidée au moindre pic (66 images jetées) ;
  - mesures du délai : « Tegra : arrivée → affichage » (horodatage natif de chaque image) et
    « Réaction de l'iPhone » (toucher sur un écran immobile → première nouvelle image reçue), dans
    Fluidité vidéo, Tactile et le bilan du journal ;
  - nouveau réglage Diagnostic « Réserve du dongle (mediaDelay) » : 300 ms (défaut) / 150 / 50.
- *English*: keyframe requests restart as soon as the iPhone connects (shorter black screen at start);
  new Diagnostic entry "Active settings", also written in the start-up log.

## 2.3-test4 — 20 décembre 2026 (son pendant les alertes, fluidité du tactile)

Contient tout le 2.3-test3, plus :

- **Plus de coupures ni de saccades du son quand l'iPhone joue une alerte** (SMS envoyé ou reçu,
  déclencheur de l'appareil photo, guidage...). Cause trouvée : CarPlay envoie l'alerte dans un
  **second flux audio, en même temps que la musique et au même format**. FK2Play ignorait le type de
  flux et versait les deux dans la même piste : deux fois trop de son pour une piste → piste
  saturée, blocs jetés, coupures puis saccades. Désormais chaque flux a sa propre piste et son propre
  thread ; Android les mélange.
- **Musique baissée pendant une alerte** (réglage Audio « Baisser la musique pendant les alertes »,
  coché) au lieu d'être coupée ; elle remonte 1,5 s après la fin de l'alerte.
- **Réserve audio** (réglage Audio, 150 ms par défaut, 0 = comme en 2.2, ou 300 ms) : encaisse les
  à-coups du Wi-Fi de l'iPhone. Après une vraie coupure, la musique reprend proprement avec une
  nouvelle réserve au lieu de hacher.
- **60 images/s** : nouveau réglage Vidéo « Images par seconde » = **Auto** (par défaut) : 60 i/s quand
  le décodeur matériel du Tegra fonctionne, 30 sinon. Défilement et réponse au toucher plus fluides.
  60 et 30 restent au choix.
- **Tactile** : les glissements identiques au précédent ne sont plus envoyés.
- **Diagnostic** : « Son » (flux reçus, blocs jetés) et « Tactile » (gestes, glissements livrés en
  retard par le Honda, images/s demandées).
- *English*: CarPlay alert sounds (messages, camera shutter, navigation) now play on their own track
  instead of overflowing the music track (no more dropouts/stutter), music is ducked during alerts,
  small audio reserve against Wi-Fi hiccups, 60 fps with the hardware decoder, touch diagnostics.
## 2.3-test3 — 19 décembre 2026 (mise en veille propre du Honda, à valider en voiture)

Retour terrain 2.3-test2 : après 33 min d'arrêt, redémarrage complet « logo Honda » (le Honda ne
s'était pas mis en veille normalement) ; après 7 min, reprise normale « logo Type R ». Le journal
montre que, dans le premier cas, FK2Play était encore en pleine activité au moment de l'arrêt.

- **Mise en veille propre** : quand le dongle disparaît (moteur coupé, USB plus alimenté), FK2Play
  libère tout de suite le décodeur vidéo (matériel Tegra compris). Toujours absent après 12 s :
  FK2Play se met **au repos** — écran CarPlay fermé (il n'empêche plus l'écran de s'éteindre),
  plus de recherche du dongle toutes les 3 s, plus de demandes d'image, service arrêté. Le retour
  du dongle au réveil ou le démarrage complet le relancent comme avant.
- **Journal de démarrage** : « Première image affichée (décodeur, X s après l'iPhone) » ; « Dongle
  absent / de retour » ; « FK2Play au repos » ; « Reprise après une veille de X min » ; un **signe
  de vie** toutes les 30 s (état de l'écran, du dongle, de l'iPhone, de l'image) rappelé au
  démarrage suivant (« Dernier signe de vie de FK2Play » après un logo Honda, « Signe de vie
  précédent » après une reprise) : il dit quand et dans quel état FK2Play s'est arrêté.
- *English*: clean Honda sleep (FK2Play releases the decoder and rests when the dongle loses power),
  first image / sleep / alive lines in the start-up log.

## 2.3-test2 — 17 décembre 2026 (écran noir après un double appel, à valider en voiture)

Retour terrain : appel commencé hors de la voiture, puis double appel → écran CarPlay noir, plus de
musique, mais CarPlay toujours actif (un appui sur l'écran noir lançait un appel). Redémarrages
« logo Honda » à répétition.

- **Écran noir réparé** : après 15 demandes d'image clé sans réponse, FK2Play abandonnait et l'écran
  restait noir pour de bon. Il continue maintenant toutes les 2 s, et une **garde écran noir** agit
  si l'écran CarPlay est affiché, que le dongle envoie des images mais que rien ne s'affiche depuis
  4 s : 1) nouvelle demande d'image, 2) décodeur recréé en logiciel (FFmpeg) jusqu'à la fin de la
  session, 3) relance de la session (pas pendant un appel, 2 fois au plus en 5 min).
- **Son après un appel** : le son par l'USB est redemandé 1 s et 5 s après chaque fin d'appel.
- **Journal de démarrage** (30 lignes) : début / fin d'appel (double appel signalé), écran noir et
  action prise, mise en veille / réveil de l'écran du Honda, arrêt complet annoncé par le Honda ;
  au démarrage complet suivant : cause probable de l'arrêt précédent et dernière ligne avant.
- Pendant la veille de l'écran du Honda, la surveillance ne relance plus le dongle.
- *English*: no more permanent black screen after a second call (keyframe requests never give up,
  black-screen guard), audio forced back to USB after each call, calls / sleep / shutdown in the start-up log.

## 2.3-test — 11 décembre 2026 (démarrage lent du Honda Connect, à valider en voiture)

Retour terrain après un mois : touches piste du volant qui répondent une fois sur deux (réparées en
passant par les réglages), CarPlay qui ne s'active pas et son parti sur le Bluetooth, FK2Play qui ne
se lance plus seule depuis que le Honda Connect démarre lentement (logo Honda, longue attente).

- **Touches du volant fiables** : si le service volant du Honda n'est pas prêt au lancement, FK2Play
  réessaie toutes les 5 s pendant 3 min (avant : une seule tentative) ; reconnexion automatique s'il
  se coupe ; tant que l'écran CarPlay est affiché, FK2Play se réannonce au Honda toutes les 5 s et
  quand l'écran reprend la main (réglage *Diagnostic → Réannonce au volant* : désactivée / 2 / 5 / 10 s).
- **Démarrage automatique** (nouvelle catégorie *Démarrage*, coché par défaut) : après un démarrage
  complet du Honda Connect, FK2Play ouvre l'écran CarPlay toute seule si le dongle est branché
  (délai réglable : 3 / 8 / 15 / 30 s). Sans dongle au bout d'une minute, FK2Play s'arrête.
- **Surveillance de CarPlay** (30 s par défaut) : dongle prêt mais pas d'iPhone → nouvelle demande
  de connexion sans fil, puis relance de la session du dongle (2 fois au plus).
- **Son via l'autoradio** : à chaque connexion de l'iPhone, FK2Play redemande au dongle le son par
  l'USB (1 s puis 5 s après), pour que l'iPhone ne reste pas sur le Bluetooth HandsFreeLink.
- **Diagnostic** : *Journal de démarrage* (20 dernières étapes avec l'heure ; toucher pour tout voir)
  et *Démarrages complets du Honda Connect* (compteur + espace libre de la mémoire interne).
- Testée dans l'émulateur Android 4.0.4 ARM avec un faux dongle et un faux service volant Honda
  (`sim/make_nophone.py` : faux dongle sans iPhone). Aucun changement dans la vidéo ni le protocole.
- *English*: steering keys now survive a slow Honda Connect boot (retry, reconnect, periodic refresh),
  optional automatic start after a full boot, CarPlay watchdog, audio forced back to USB on each
  iPhone connection, start-up log in Diagnostic.

## 2.2 — 18 novembre 2026 (interface en anglais)

- **FK2Play suit la langue de l'autoradio** : français si le Honda Connect est réglé en français,
  **anglais** dans toutes les autres langues (réglages, messages d'état, diagnostic, test du micro,
  notification). Les réglages passent par `res/values` (anglais) et `res/values-fr` (français) ;
  les textes du code Java par `Tr.s(fr, en)`.
- **Modes d'emploi en anglais** : `docs/en/User_guide_FK2Play_RC3.pdf` et
  `docs/en/User_guide_FK2Play_all_versions.pdf` ; page « Nouveautés 2.2 » en tête des PDF français.
- Aucun changement dans la vidéo, le son, les touches du volant ni le protocole du dongle.
- *English*: FK2Play now follows the head unit language (French or English) and ships English user guides.

## 2.1 — 17 novembre 2026 (décodage vidéo matériel, version stable)

- **Validée en voiture** (Civic Type R FK2, RC3) : `Materiel : OMX.Nvidia.h264.decode 800x480`,
  30 images/s, 0 image jetée ; fluide, prise en charge immédiate, appels et retour depuis la radio OK.
- Regroupe les essais 2.1-test et 2.1-test2 ci-dessous. Merci à **MaKi83** (OpenDroidAuto) pour
  omxvideocodec et son accord.

### 2.1-test2 — 17 novembre 2026 (diagnostic du décodeur)

- *Diagnostic → Décodeur vidéo actif* affiche désormais le **dernier décodeur utilisé** (matériel ou
  logiciel, composant, images affichées/jetées, il y a combien de temps) : l'écran Réglages masque
  CarPlay, donc aucun décodeur ne tournait au moment de la lecture et la ligne indiquait « aucun ».

### 2.1-test — 16 novembre 2026 (décodeur vidéo matériel, à valider en voiture)

- **Décodage vidéo matériel** : l'image CarPlay (H.264) est décodée par la puce vidéo du Tegra 3
  (OMX, via libstagefright d'Android 4.0.4) et affichée directement, au lieu d'être décodée en logiciel
  par FFmpeg. Objectif : processeur beaucoup moins chargé, moins de chauffe, plus de marge.
  Code basé sur le module **omxvideocodec d'OpenDroidAuto, de MaKi83**, réutilisé avec son accord
  — merci !
- **Repli automatique sur FFmpeg** si le décodeur matériel n'est pas disponible ou ne produit pas
  d'image ; FFmpeg reste aussi utilisé pendant un appel (décodage sans écran) pour le retour
  instantané, puis le matériel reprend à l'image clé suivante.
- Réglages : *Vidéo → Décodeur vidéo* (Automatique / Logiciel uniquement) ; *Diagnostic → Décodeur
  vidéo actif* (composant, images affichées, images jetées, raison d'un éventuel repli).
- Compilation : `scripts/get_ics_sdk.sh` (en-têtes et bibliothèques AOSP 4.0.4, non publiés) puis
  `scripts/build_omx.sh`.

## 2.0 — 16 novembre 2026 (première version stable)

Première version qui n'est plus une bêta : validée en voiture (Civic Type R FK2, Honda Connect RC3,
dongle CPC200-CCPA, iPhone en CarPlay sans fil). Elle réunit le travail de la 1.7 (jamais publiée
séparément) :

- **Touches du volant** : **piste suivante / précédente** pour CarPlay, et le **volume reste géré par le
  Honda** (réactif, affiché au tableau de bord). FK2Play se signale au service volant du Honda Connect
  quand l'écran CarPlay est affiché ; le Honda lui envoie alors les touches piste. Méthode découverte
  par **MaKi83** (OpenDroidAuto) — merci ! Réglages de secours en *Diagnostic* (mode d'inscription A/B/C,
  inversions, journal des touches).
- **Fluidité** : image plus fluide et plus réactive quand l'autoradio est chargé, son qui ne freine plus
  l'image, rattrapage du retard, décodage sur deux cœurs du Tegra 3.
- **Appels** : retour immédiat sur CarPlay à la fin d'un appel.
- Validé en voiture : image, tactile, musique, appels via HandsFreeLink, CarPlay en arrière-plan,
  fluidité, touches du volant.

### Détail du développement de la 2.0 (ex-1.7, builds 8 à 15)

Objectif : une image plus fluide et plus réactive quand le Honda Connect est chargé (Tegra 3,
Android 4.0.4, logiciels Honda qui tournent en même temps), et un retour immédiat sur CarPlay à la
fin d'un appel. La 1.6 n'a pas été publiée (essai personnel abandonné).

- **Piste suivante / précédente au volant — service volant Honda** (build 10) : le Honda Connect ne
  transmet pas ces touches par les voies Android standard (vérifié en voiture avec le build 9). FK2Play
  s'inscrit désormais auprès du service volant du Honda Connect (SteeringMenuService) quand l'écran
  CarPlay est affiché. Méthode découverte par MaKi83 (OpenDroidAuto) — merci ! Réglage *Adresse
  volant Honda* (260 par défaut) ; en Diagnostic, *Service volant Honda* indique l'état de la connexion.
  Build 11 : les codes du Honda (65534 précédent, 65535 suivant) sont reconnus ; le volume
  Build 12 : en réalité le Honda envoie ces touches à l'écran FK2Play avec des codes **négatifs**
  (-65534 précédent, -65535 suivant, -65532/-65533 volume). Ils sont désormais reconnus ; le volume
  au volant règle le son CarPlay (options *Inverser volume + / -* et *Méthode du volume au volant*
  en Diagnostic).
  Build 13 : codes corrigés après essai (volume + -65535, volume − -65534, pistes -65532/-65533) ;
  le volume est rendu au Honda (volume réel et affichage au tableau de bord) ; option *Inverser
  suivant / précédent*.
  Build 14 : *Fenêtre volume* (3 s par défaut) — après un appui volume, le Honda garde le volume
  quelques secondes, les appuis suivants sont instantanés ; *Mode d'inscription volant* A/B/C
  (Diagnostic) pour chercher un mode où le Honda garde le volume.
  Build 15 : **mode C par défaut**, validé en voiture — le Honda garde le volume (instantané,
  affichage au tableau de bord) et les touches piste vont à CarPlay, sans délai.
- **Piste suivante / précédente au volant** (build 9, après le premier essai en voiture) : FK2Play se
  déclare lecteur multimédia auprès d'Android (focus audio, récepteur MEDIA_BUTTON, RemoteControlClient)
  pour recevoir les touches musique du volant, même quand l'écran CarPlay n'est pas affiché. Les codes
  MEDIA_NEXT/PREVIOUS, FAST_FORWARD/REWIND, CHANNEL_UP/DOWN et DPAD droite/gauche passent piste
  suivante / précédente. Option *Touches musique du volant* (cochée) ; en Diagnostic, *Dernières
  touches reçues* liste les 8 dernières touches et la commande envoyée.

- **Retour immédiat sur CarPlay à la fin d'un appel** : FK2Play n'attend plus que le Honda quitte
  son écran téléphone, il revient lui-même au premier plan (seulement si CarPlay était affiché avant
  l'appel, ou dans la minute précédente). Pendant l'appel, l'image CarPlay reste à jour en arrière-plan,
  donc elle s'affiche **instantanément** au retour. Option *Revenir à CarPlay dès la fin d'un appel*
  (cochée par défaut).
- **Retour instantané** sur l'écran CarPlay depuis une autre appli : la dernière image s'affiche tout
  de suite, puis l'image en direct ; l'image clé est redemandée si elle tarde.
- **Le son ne freine plus l'image** : l'écriture du son se fait dans un thread audio dédié. Avant, un
  tampon audio plein (rafale après une coupure Wi-Fi, léger décalage d'horloge iPhone/autoradio)
  bloquait la réception USB, donc l'image.
- **Rattrapage du retard** : si des images s'accumulent, seule la plus récente est affichée ; le
  retard se résorbe au lieu de durer. Fini le cercle vicieux de la 1.5 (une surcharge passagère la
  faisait tomber durablement à quelques images/s).
- **Fluidité automatique** : décodage allégé (filtre anti-blocs sauté) tant que l'autoradio n'arrive
  pas à suivre, retour à la normale après 3 s sans retard. Option désactivable.
- **Deux cœurs** : sur le Tegra 3 (4 cœurs), décodage et affichage tournent en parallèle.
- **Format d'affichage choisi sur l'appareil** : au démarrage, FK2Play mesure le coût réel d'affichage
  en 16 bits (RGB565) et en 32 bits (RGBX, conversion NEON) et garde le plus rapide.
- **Tactile** : l'envoi au dongle ne bloque plus l'écran, et les glissements en attente sont fusionnés
  (l'iPhone reçoit toujours la dernière position du doigt).
- Moins de travail pour le ramasse-miettes Android : plus d'allocation par image vidéo ou bloc audio.
- Diagnostic : réglages *Affichage sur un 2e cœur* et *Format d'affichage* (automatiques par défaut,
  utiles en cas de souci) ; mesures de réactivité dans le journal Android (`FK2Stat`).
- Banc d'essai reproductible : `sim/make_bench.py` + `sim/run_bench.sh` (émulateur Android 4.0.4,
  faux dongle en temps réel avec musique, coupures Wi-Fi, appel, pic de charge et gestes tactiles).

Mesures sur ce banc (émulateur volontairement surchargé ; 4 passages de la 1.5, 5 de la 1.7) :

| | 1.5 | 1.7 |
|---|---|---|
| Images affichées par seconde | 8,7 à 9,6 | 10 à 13 |
| Retard moyen de l'image | 159 à 172 ms | 74 à 78 ms |
| Images perdues (par 5 s) | ≈ 103 | 5 à 19 |
| Réception USB bloquée par le son (par 5 s) | 3,3 à 4,2 s | 0,02 à 0,03 s |
| Temps de l'écran pour un geste tactile | 2,0 à 2,8 ms | 0,2 à 0,9 ms |
| Retour sur CarPlay après un appel | 1,2 à 1,8 s *après* que le Honda a rouvert FK2Play | 0,2 à 0,3 s, sans attendre le Honda |
| Retour sur CarPlay depuis une autre appli | 0,3 à 0,7 s | 0,02 à 0,04 s (dernière image) |

L'émulateur n'a qu'un cœur et un affichage logiciel : les valeurs absolues ne sont pas celles du
Tegra 3, seul l'écart entre les versions compte. À confirmer en voiture.

## 1.5-beta — 15 novembre 2026 (CarPlay en arrière-plan)

Retour d'essai : quitter l'écran CarPlay (pour aller dans les réglages par exemple) coupait
FK2Play ; environ 20 s plus tard, FK2Play se rouvrait de force et fermait l'appli en cours.
Cause : la session avec le dongle était fermée en quittant l'écran ; privé de battement de cœur,
le dongle redémarrait et son rebranchement USB relançait FK2Play.

- **CarPlay continue en arrière-plan** : la connexion au dongle vit maintenant dans un service
  Android au premier plan (`CarPlayService`). Musique, appels, Siri et battement de cœur continuent
  pendant que l'on navigue dans le Honda Connect ; seule l'image est mise en pause. Au retour
  (icône FK2Play ou notification), l'image revient immédiatement, sans reconnexion.
- Les réglages qui doivent être envoyés au dongle (résolution, images/s, mode nuit, Wi-Fi, micro,
  son USB) déclenchent une reconnexion de quelques secondes au retour dans FK2Play ; les autres
  s'appliquent tout de suite.
- Si le dongle est débranché pendant que FK2Play est en arrière-plan, le service s'arrête ; le
  rebranchement relance FK2Play comme avant.

## 1.4-beta — 15 novembre 2026 (appels par le kit mains libres d'origine)

Sur la Civic Type R FK2 testée, le micro de la voiture n'est pas accessible aux applis Android
(le test du micro ne trouve rien) : il est câblé sur le module Bluetooth du Honda.

- **Nouvelle option « Appels via le Bluetooth de la voiture »** (idée de jessycloes-oss) :
  la musique et CarPlay restent par USB, et au début de chaque appel FK2Play demande au dongle de
  basculer le son sur le Bluetooth. La voiture prend alors l'appel avec son kit mains libres
  d'origine (HandsFreeLink) : micro, haut-parleurs et touches du volant d'origine. À la fin de
  l'appel, le Honda revient sur FK2Play, qui repasse le son en USB. L'iPhone doit rester
  connecté à HandsFreeLink.
- **Touche « raccrocher » du volant** : sur le Honda Connect, elle arrive comme RETOUR
  (code 4). Pendant un appel géré par FK2Play, elle raccroche au lieu de quitter l'appli.
- Test du micro : si aucun micro n'est trouvé, il conseille l'option ci-dessus.

## 1.3-beta — 15 novembre 2026 (appels téléphoniques)

Retours de l'essai sur Civic Type R FK2 (RC3) : le son du correspondant n'arrivait pas, le micro
ne transmettait rien, et les touches téléphone du volant ne raccrochaient plus.

- **Appels** : le micro envoie désormais au dongle un flux régulier toutes les 40 ms (du silence
  si le micro de la voiture ne donne rien). Avec « Utiliser le micro de la voiture » coché, l'appel
  ne se fige plus et le son du correspondant passe.
- **Nouveau : test du micro de la voiture** (Réglages → « Tester le micro de la voiture »). Essaie
  toutes les sources audio d'Android (MIC, VOICE_COMMUNICATION, VOICE_RECOGNITION, CAMCORDER,
  DEFAULT) à 16, 48 et 8 kHz pendant que vous parlez, retient celle qui vous entend le mieux, ou
  indique qu'aucun micro n'est accessible (il faut alors un dongle CCPA-MIC).
- **Touches téléphone du volant** : décrocher (CALL) et raccrocher (ENDCALL, ou touche mains libres
  pendant un appel) sont transmis à CarPlay.
- **Diagnostic** : option « Afficher le code des touches » pour identifier les touches du volant
  que FK2Play ne reconnaît pas encore.
- **Nouvelle icône « Réglages FK2Play »** dans la liste des applis : réglages accessibles même si la
  touche MENU est gardée par le Honda Connect.
- Lecture/pause au volant : commande « lecture/pause » unique de CarPlay.
- Modes d'emploi : déconnecter l'iPhone du Bluetooth d'origine du Honda (HandsFreeLink), sinon le
  Honda peut couper le son des appels CarPlay.

## 1.2-beta — 15 novembre 2026 (premier essai réel réussi)

**Premier essai dans une vraie voiture : réussi.** Civic Type R FK2, Honda Connect RC3
(build 09.08C.00.1123), dongle Carlinkit CPC200-CCPA, iPhone en CarPlay sans fil : image,
tactile, musique et commandes du volant fonctionnent.

- Correction : la fenêtre « Phase dongle : … » restait affichée en permanence par-dessus CarPlay.
  Les messages d'information du dongle (phase, firmware, appareil) ne s'affichent plus que
  3 secondes, et plus du tout dès que l'image CarPlay est là.
- Modes d'emploi : dans Honda Permissions → Process Controls, **SoundInterrupt et
  SoundInterruptMute doivent être sur OFF**, sinon les touches de volume du volant ne
  répondent plus (constaté lors de l'essai réel).

## 1.1-beta — 5 novembre 2026 (pré-version, jamais testée en voiture)

Première version publique, pour les **testeurs**. Validée uniquement sur un Honda Connect simulé
(émulateur Android 4.0.4 ARM, écran 800x480, faux dongle rejouant un flux CarPlay).

- Lecture USB avec délai maximal de 500 ms : évite un processus bloqué sur le noyau Linux 3.1 du Honda Connect si le dongle se tait.
- Lien USB fermé seulement après l'arrêt du thread de lecture (évite un plantage natif d'Android 4.0).
- Une seule session dongle à la fois, même en cas d'allers-retours rapides vers l'accueil.
- Diagnostic USB affiché si le dongle n'est pas détecté (« USB hote Android : oui/NON », périphériques vus).
- Micro : repli 48 kHz / 8 kHz, puis micro du dongle (modèle CCPA-MIC) si celui de l'autoradio est inaccessible.
- Décodeur vidéo en priorité normale : ne prend jamais le pas sur les services du Honda Connect.
- Touche MENU de l'autoradio → réglages.
- Mode simulation (faux dongle) réservé aux APK de test, inactif dans l'APK publié.
- APK signé avec la clé officielle du projet (empreinte dans le README).

Résultats de la simulation : 0 plantage, 0 blocage sur 4 minutes et 10 sessions, mémoire stable
(~12 Mo), 17/17 tests du protocole.
