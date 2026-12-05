# Bande Wi-Fi

Application Android pour choisir la bande **2,4 GHz**, **5 GHz** (ou 6 GHz) sur un même réseau Wi-Fi (même nom/SSID diffusé par les deux émetteurs de la box).

## Fonctions

- Connexion actuelle : réseau, bande, canal, signal, débit, émetteur (BSSID)
- Liste des émetteurs du réseau, groupés par bande, meilleur signal repéré (★)
- Boutons **2,4 GHz / 5 GHz / 6 GHz** : verrouille sur le meilleur émetteur de la bande
- Appui sur un émetteur précis : verrouillage sur celui-ci (utile en mesh)
- **Auto** : retire le verrou, Android choisit
- Mot de passe Wi-Fi chiffré localement (AES-GCM, Android Keystore), jamais affiché

## Principe technique

Android ne permet pas à une appli de modifier un réseau enregistré par le système. L'appli crée son propre profil Wi-Fi avec le champ `BSSID` renseigné (verrou sur un émetteur). Cette API n'est accessible qu'aux applis ciblant **targetSdk 28** : c'est volontaire.

## Première utilisation (une seule fois)

1. Paramètres > Wi-Fi > votre réseau > **Oublier**
2. Ouvrir l'appli, autoriser la localisation (exigée par Android pour lister les réseaux)
3. Choisir la bande, saisir le mot de passe

Ensuite, un appui suffit pour basculer.

## Limites

- Box avec « band steering » activé : elle peut renvoyer le téléphone sur l'autre bande. Le désactiver dans l'interface de la box.
- En mode verrouillé, pas de bascule automatique si on s'éloigne de l'émetteur : repasser en **Auto**.
- Désinstaller l'appli supprime son profil Wi-Fi.
- Réseaux d'entreprise (EAP) non pris en charge.
- Play Protect peut signaler une appli « conçue pour une ancienne version d'Android » (targetSdk 28) : installer quand même.

## Build

GitHub Actions (`.github/workflows/build.yml`) à chaque push sur `main` : APK dans **Releases** et dans les artefacts du run.

Signature stable (optionnel) : ajouter le secret `KEYSTORE_BASE64` (contenu base64 d'un `debug.keystore`), sinon chaque build est signé avec une clé différente et une mise à jour impose de désinstaller.
