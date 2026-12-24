# NX Manual Remote

Une interface de réglages manuels, façon appareil reflex, pour le Remote Viewfinder de l'ancienne application Android Samsung Smart Camera App (version 1.4.0_180703).

> Projet non officiel, sans lien avec Samsung ni avec un autre fabricant d'appareils photo. Les marques citées appartiennent à leurs propriétaires.

**Ce dépôt ne contient ni l'application d'origine, ni l'application modifiée.** Il contient le code de la nouvelle interface et les scripts qui l'ajoutent à votre propre copie de l'APK.

## Ce que ça change

- Mode, vitesse, ouverture, échelle d'exposition −3…+3 et ISO toujours affichés.
- Molette tactile : touchez une valeur, puis faites glisser ou utilisez les flèches. Le réglage part vers l'appareil quand vous vous arrêtez.
- Flash, balance des blancs, mesure, acquisition, AF, qualité, taille, vidéo, flux et stockage en tuiles autour de l'image.
- Une disposition pour le portrait, une autre pour le paysage.

## État du projet

L'interface a été testée dans un simulateur maison et le code de l'APK a été vérifié. **Elle n'a pas encore été testée sur un vrai téléphone relié à un appareil photo.** Les retours sont les bienvenus dans les issues.

## Limites

- La nouvelle interface ne s'affiche que si l'appareil photo permet de régler l'exposition à distance. Sinon, l'écran d'origine reste en place.
- L'application d'origine ne contient que du code natif 32 bits : elle ne s'installe pas sur les téléphones uniquement 64 bits.

## Fabriquer l'APK

Il faut Ubuntu ou Debian (WSL convient aussi) :

```bash
sudo apt install default-jdk-headless dalvik-exchange libandroid-23-java curl unzip python3-pil python3-numpy
```

Récupérez l'APK d'origine par vos propres moyens (version `1.4.0_180703`, variante `armeabi-v7a`), puis :

```bash
./build.sh chemin/vers/original.apk
```

Le script vérifie l'APK, télécharge les outils nécessaires depuis GitHub et crée `dist/nx-manual-remote.apk`.

## Installer

1. Désinstallez l'application d'origine : la signature est différente, Android refuse donc la mise à jour.
2. Installez `dist/nx-manual-remote.apk` en autorisant les sources inconnues.

L'APK est signé avec une clé de débogage publique. Gardez-le pour votre usage personnel et ne le redistribuez pas : il contient du code et des images de Samsung.

## Comment ça marche

| Fichier | Rôle |
| --- | --- |
| `src/…/ReflexHud.java` | Toute la nouvelle interface : disposition, dessin, molette tactile |
| `tools/patch.py` | Ajoute trois appels à `ReflexHud` dans l'application décodée |
| `tools/recolor.py` | Passe les icônes « appuyées » du bleu à l'orange |
| `build.sh` | Enchaîne décodage, compilation, assemblage et signature |

La communication avec l'appareil photo, le déclenchement, l'autofocus et l'enregistrement vidéo restent ceux de l'application d'origine.

## Contribuer

Voir [CONTRIBUTING.md](CONTRIBUTING.md) (en anglais). Les messages de commit suivent la convention [Conventional Commits](https://www.conventionalcommits.org/fr/v1.0.0/).

## Licence

MIT pour le contenu de ce dépôt (voir `LICENSE`). Cette licence ne couvre pas l'application d'origine.
