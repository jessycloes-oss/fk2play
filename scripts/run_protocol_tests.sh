#!/usr/bin/env bash
# Compile et execute les tests du protocole (Java pur, sans Android ni materiel).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$(mktemp -d)"
javac --release 8 -d "$OUT" "$ROOT"/app/src/main/java/com/fk2play/protocol/*.java "$ROOT"/app/src/main/java/com/fk2play/Tr.java "$ROOT"/test/com/fk2play/protocol/ProtocolTest.java 2>&1 | grep -v "warning" || true
java -cp "$OUT" com.fk2play.protocol.ProtocolTest
# 3.0 : reecriture du SPS (affichage immediat sur le Tegra)
javac --release 8 -d "$OUT" "$ROOT"/app/src/main/java/com/fk2play/Tr.java "$ROOT"/app/src/main/java/com/fk2play/video/SpsFixer.java "$ROOT"/test/com/fk2play/video/SpsFixerTest.java 2>&1 | grep -v "warning" || true
java -cp "$OUT" com.fk2play.video.SpsFixerTest
# 3.0-test (6e livraison) : suivi de l'etat du Honda
javac --release 8 -d "$OUT" "$ROOT"/app/src/main/java/com/fk2play/Tr.java "$ROOT"/app/src/main/java/com/fk2play/HondaDiff.java "$ROOT"/test/com/fk2play/HondaDiffTest.java 2>&1 | grep -v "warning" || true
java -cp "$OUT" com.fk2play.HondaDiffTest
# 3.1 : ouvrir ou non l'ecran CarPlay au retour du dongle
javac --release 8 -d "$OUT" "$ROOT"/app/src/main/java/com/fk2play/ReturnPolicy.java "$ROOT"/test/com/fk2play/ReturnPolicyTest.java 2>&1 | grep -v "warning" || true
java -cp "$OUT" com.fk2play.ReturnPolicyTest
# Mesure de fluidite apres une reconnexion de l'iPhone (horloge Android simulee : test/stubs)
javac --release 8 -d "$OUT" "$ROOT"/test/stubs/android/{os/SystemClock,util/Log}.java "$ROOT"/app/src/main/java/com/fk2play/{Tr,Stats,VideoQuality}.java "$ROOT"/app/src/main/java/com/fk2play/protocol/Msg.java "$ROOT"/test/com/fk2play/VideoQualityTest.java 2>&1 | grep -v "warning" || true
java -cp "$OUT" com.fk2play.VideoQualityTest
# 3.1 : compte des coupures de la musique
javac --release 8 -d "$OUT" "$ROOT"/app/src/main/java/com/fk2play/Tr.java "$ROOT"/app/src/main/java/com/fk2play/audio/AudioGaps.java "$ROOT"/test/com/fk2play/audio/AudioGapsTest.java 2>&1 | grep -v "warning" || true
java -cp "$OUT" com.fk2play.audio.AudioGapsTest
# 3.1-beta2 : erreurs USB a la suite
javac --release 8 -d "$OUT" "$ROOT"/app/src/main/java/com/fk2play/usb/UsbRecovery.java "$ROOT"/test/com/fk2play/usb/UsbRecoveryTest.java 2>&1 | grep -v "warning" || true
java -cp "$OUT" com.fk2play.usb.UsbRecoveryTest
