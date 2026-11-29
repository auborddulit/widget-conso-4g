# Conso 4G — widget Android Bouygues + RED by SFR

> **Application non officielle.** Elle n'est ni affiliée, ni approuvée, ni soutenue par
> Bouygues Telecom ou SFR / RED by SFR. Ces noms sont des marques de leurs propriétaires.
> L'app interroge les mêmes services privés que les espaces client des opérateurs : ils peuvent
> changer ou être restreints à tout moment, et leur usage par une app tierce n'est pas prévu par
> les conditions d'utilisation des opérateurs. À utiliser à vos risques, pour vos propres lignes.

Un widget d'écran d'accueil avec **deux barres de progression** : la conso data de la ligne
Bouygues Telecom et celle de la ligne RED by SFR, récupérées directement depuis les espaces client.
Les deux lignes peuvent être sur des téléphones différents : tout passe par Internet.

## Installer

1. Sur le téléphone, ouvrir la page **[Releases → latest](../../releases/tag/latest)** et toucher `ConsoWidget.apk`.
2. Autoriser l'installation depuis le navigateur si Android le demande.
3. Ouvrir l'app **Conso 4G** et configurer les deux lignes (voir ci-dessous).
4. Appui long sur l'écran d'accueil → **Widgets** → **Conso data Bouygues / RED**.

Chaque push sur `main` recompile l'APK (GitHub Actions), publie une version numérotée
(`v1.0.N`, avec la liste des changements, pour pouvoir revenir en arrière) et met à jour `latest`.
L'APK est toujours signé avec la même clé, donc les mises à jour s'installent par-dessus.

### Clé de signature

La clé n'est pas dans le dépôt : elle est lue dans deux secrets GitHub Actions,
`KEYSTORE_BASE64` (le fichier `.jks` en base64) et `KEYSTORE_PASSWORD`.
Sans ces secrets (fork, pull request), l'APK est signé avec une clé de debug et rien n'est publié.

## Configurer

**Bouygues Telecom** : bouton **Se connecter**. La vraie page de connexion Bouygues s'ouvre
(captcha et code SMS compris). Une fois connecté, l'app garde la session pour redemander un
jeton en arrière-plan. Si Bouygues coupe la session, le widget affiche « Reconnexion nécessaire ».

**RED by SFR** : identifiant + mot de passe de l'espace client RED, et le numéro de la ligne (06…).
Le mot de passe est chiffré avec une clé de l'Android Keystore.

Le champ **Forfait (Go)** sert seulement si l'opérateur ne renvoie pas le total (150 Go et 130 Go par défaut).

## Alertes

Dans l'app, carte **Alertes** (notifications, au plus une par alerte et par mois) :
80 % et 95 % du forfait utilisés, conso plus rapide que le mois (5 points d'écart ou plus),
reconnexion nécessaire.

## Utiliser le widget

- 4 × 1 cases : une ligne par opérateur (nom, barre, chiffres). Agrandi en hauteur, il affiche
  aussi la date de renouvellement et l'heure de mise à jour.
- Toucher le widget : actualiser tout de suite. Toucher un nom d'opérateur : ouvrir l'app.
- Appui long → réglages (Android 12+), ou bouton **Apparence** dans l'app :
  couleurs (opérateurs, Material You ou une couleur perso par ligne), noms affichés,
  transparence du fond, chiffres (utilisé / restant / %), fréquence d'actualisation (30 min à 6 h).
- Deuxième nombre à droite, au choix : **marge** estimée au renouvellement (par défaut ; en Go
  ou en % selon le format, en rouge si négative = dépassement prévu), Go par jour, J-x ou rien.
  L'estimation mélange le rythme régulier du forfait (début de mois) et votre rythme réel (fin de mois).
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

## Licence

[GPL-3.0](LICENSE). Vous pouvez utiliser, modifier et redistribuer ce code ; toute version
dérivée distribuée doit rester sous GPL-3.0 avec son code source.

La partie RED by SFR s'appuie sur les travaux du projet
[sfrmobile-api](https://github.com/maelgangloff/sfrmobile-api) (GPL-3.0), et la partie Bouygues
sur un [script de Bertrand Martel](https://gist.github.com/bertrandmartel/71825d8be746e482b776a977e0f38e53).
