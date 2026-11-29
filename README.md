# Conso 4G — widget Android Bouygues + RED by SFR

Un widget d'écran d'accueil avec **deux barres de progression** : la conso data de la ligne
Bouygues Telecom et celle de la ligne RED by SFR, récupérées directement depuis les espaces client.
Les deux lignes peuvent être sur des téléphones différents : tout passe par Internet.

## Installer

1. Sur le téléphone, ouvrir la page **[Releases → latest](../../releases/tag/latest)** et toucher `ConsoWidget.apk`.
2. Autoriser l'installation depuis le navigateur si Android le demande.
3. Ouvrir l'app **Conso 4G** et configurer les deux lignes (voir ci-dessous).
4. Appui long sur l'écran d'accueil → **Widgets** → **Conso data Bouygues / RED**.

Chaque push sur `main` recompile l'APK (GitHub Actions) et remplace la release `latest`.
L'APK est toujours signé avec la même clé, donc les mises à jour s'installent par-dessus.

## Configurer

**Bouygues Telecom** : bouton **Se connecter**. La vraie page de connexion Bouygues s'ouvre
(captcha et code SMS compris). Une fois connecté, l'app garde la session pour redemander un
jeton en arrière-plan. Si Bouygues coupe la session, le widget affiche « Reconnexion nécessaire ».

**RED by SFR** : identifiant + mot de passe de l'espace client RED, et le numéro de la ligne (06…).
Le mot de passe est chiffré avec une clé de l'Android Keystore.

Le champ **Forfait (Go)** sert seulement si l'opérateur ne renvoie pas le total (150 Go et 130 Go par défaut).

## Utiliser le widget

- 4 × 1 cases : une ligne par opérateur (nom, barre, chiffres). Agrandi en hauteur, il affiche
  aussi la date de renouvellement et l'heure de mise à jour.
- Toucher le widget : actualiser tout de suite. Toucher un nom d'opérateur : ouvrir l'app.
- Appui long → réglages (Android 12+), ou bouton **Apparence** dans l'app :
  couleurs (opérateurs, Material You ou une couleur perso par ligne), noms affichés,
  transparence du fond, chiffres (utilisé / restant / %), fréquence d'actualisation (30 min à 6 h).
- Temps écoulé du forfait, au choix : un **repère** (trait à la date du jour dans la barre),
  une **barre** fine sous la conso, une **teinte** claire dans la barre, ou rien.

## Si ça ne marche pas

Aucun des deux opérateurs ne publie d'API officielle pour les particuliers. L'app utilise les
mêmes appels que leurs sites et applis, et ces appels peuvent changer sans prévenir.

Dans l'app, la section **Diagnostic** affiche les réponses des serveurs (jetons et mots de passe
masqués). **Copier** ou **Partager** ce diagnostic suffit en général pour corriger l'analyse.

## Technique

- Kotlin, Material 3 (couleurs dynamiques, bord à bord), WorkManager pour l'actualisation.
- Widget en `RemoteViews` responsive (Android 12+), rayon d'angle système, couleurs jour/nuit,
  activité de configuration `reconfigurable|configuration_optional`, ajout direct via `requestPinAppWidget`.
- `BytelClient.kt` : OAuth2 implicite (`oauth2.bouyguestelecom.fr`), puis
  `api.bouyguestelecom.fr/personnes/{id}/contrats-signes` → lien `suiviConsoMobile`.
- `RedClient.kt` : jeton CAS SFR (`createToken.json`) puis
  `selfcare-webservices.sfr.fr/infoconso-mobile-mid/.../conso/{ligne}`
  (d'après [sfrmobile-api](https://github.com/maelgangloff/sfrmobile-api)).
- Compilation locale : `./gradlew assembleRelease` (JDK 17 et SDK Android requis).
