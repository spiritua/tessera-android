# Marque Luzelle

## Nom

**Luzelle**, le même nom en français et en anglais. On l'écrit toujours avec une majuscule, sans article dans le logo (« Luzelle », pas « La Luzelle ») et sans traduction (pas de « Firefly »).

> Les textes de l'appli, la documentation et les textes légaux portent désormais le nom Luzelle (anciennement Luciole et Tessera) ; les identifiants techniques gardent l'ancien nom (voir `docs/NOM.md`). Ce document couvre la marque : logo, icône, splash et animation d'ouverture.

## Sens

**Luzelle** est un nom inventé : *luz* (« lumière » en espagnol et en portugais) et la terminaison française *-elle*, soit « petite lumière ». La luciole reste le symbole de la marque ; les textes de l'appli disent « la luciole l'emporte », « une luciole de plus ».

Une luciole émet un **code lumineux que seul son partenaire sait lire** : chaque espèce a sa séquence d'éclats, et seul le partenaire y répond. Luzelle fait la même chose : un message n'a de sens que pour la personne à qui il est destiné.

Le logo raconte cette idée : **le vol de la luciole dessine la conversation**, comme sur une photo de lucioles en pose longue. Sa trace lumineuse dessine d'un seul trait une bulle de conversation, puis s'enroule vers l'intérieur et devient un combiné. La luciole se pose au bout du trait. Dans l'animation d'ouverture, sa lanterne émet **deux éclats**, le signal codé, et le nom s'allume à leur rythme.

## Direction (v2)

« Photo en pose longue d'une luciole la nuit », avec une élégance française sobre : pas de néon, pas de gadget, pas de drapeau.

- **La trace** est fine et calligraphique : son épaisseur varie comme celle d'une plume (pleins et déliés, plume à −35°). Elle est **pulsée** : la luciole clignote, donc la trace alterne des éclats lumineux et des passages plus sombres. Le cœur est blanc chaud, le corps jaune-vert bioluminescent, avec un halo doux.
- **Le vol est naturel** : la vitesse varie (ralentis dans les virages, deux courtes pauses, freinage avant de se poser), avec de petites oscillations latérales qui s'amortissent sur le logo final. Plus la luciole va lentement, plus la trace est lumineuse, comme sur une vraie photo.
- **La luciole** est petite et réaliste, vue de dessus. On reconnaît un vrai lampyre : pronotum en bouclier avec des marges d'or pâle translucide et une tache sombre, élytres noir bleuté à reflets irisés discrets bordés d'un filet d'or, antennes fines, lanterne au bout de l'abdomen. En vol, les élytres s'ouvrent et les ailes de verre battent (flou de battement).
- **Le fond** est une nuit bleutée, avec quelques lucioles lointaines floues qui clignotent (bokeh).

## Le dessin

- **Un seul trait continu**, inchangé depuis la v1 (`geom.py`). Il part de la pointe de la queue de la bulle (en bas à gauche), fait le tour de la bulle dans le sens horaire, puis s'enroule vers l'intérieur et trace le contour du combiné (incliné à 45°).
- **Le logo statique** est l'image finale de l'animation : la trace complète avec un pointillé lumineux discret, et la luciole posée, la lanterne sur l'extrémité du trait.
- **L'icône** reprend la même trace avec un trait plus franc (2,35 fois la plume) pour rester lisible à 48 px. La luciole y devient un point de lumière.
- **Repère commun** : le viewport 108 × 108 de l'icône adaptative. Le logo tient dans un cercle de rayon 32 centré (zone de sécurité de 33 dp). Plume : 0,30 (délié) à 1,22 (plein). Luciole : 6,2 unités de long.

## Couleurs

| Rôle | Couleur | Usage |
|---|---|---|
| Nuit | `#080B12` → `#030407` | fond de l'animation, du splash (`#06080D`) et de l'icône (`#0B0F18` → `#040508`) |
| Lueur | `#D0EC68` | corps de la trace |
| Cœur chaud | `#FFFBE6` | filet au cœur de la trace, lanterne |
| Halo | `#E0F296` → `#96CC5C` | halo de la trace et de la lanterne, bokeh |
| Or pâle | `#D9C38A` | filets des élytres et du pronotum, antennes |
| Encre | `#0C0E14` | corps de la luciole |
| Ivoire lumineux | `#F6EEC8` | mot « Luzelle » sur fond sombre (avec un halo `#E0F296` discret) |
| Encre claire | `#1C2824` | trait et mot sur fond clair |
| Papier | `#F6F3EC` | fond clair |

Le rouge `#FF6B6E` n'apparaît jamais dans la marque : il reste réservé au danger.

## Typographie

Le mot « Luzelle » est composé en **Cormorant Garamond Regular**, une Garamond française (licence SIL OFL, fichier embarqué dans `app/src/main/res/font/cormorant_garamond_regular.ttf`, copie et licence dans `docs/marque/fonts/`). Casse normale, léger espacement des lettres (0,07 em au repos), 46 sp dans l'animation, sous le logo. Sur fond sombre il est ivoire lumineux, comme éclairé par la luciole, jamais blanc pur.

## Versions

| Version | Fichier | Quand l'utiliser |
|---|---|---|
| Logo officiel (PNG) | `logos.py` → `logo-sombre.png`, `logo-clair.png`, `logo-monochrome.png`, et `logo-nom-*.png` (avec le nom) | documents, site, réseaux : rendu exact de l'image finale |
| Sombre (SVG) | `docs/marque/out/logo-sombre.svg` | version vectorielle, sur fond sombre |
| Claire (SVG) | `docs/marque/out/logo-clair.svg` | fonds clairs : plume d'encre, sans halo |
| Monochrome (SVG) | `docs/marque/out/logo-monochrome.svg` | une seule couleur (gravure, tampon) |
| Icône adaptative | `app/src/main/res/drawable/ic_launcher_{foreground,background,monochrome}.xml` | lanceur Android, `ic_launcher` et `ic_launcher_round` |
| Splash Android 12+ | `values-v31/themes.xml` → `windowSplashScreenAnimatedIcon` = `ic_splash_logo` (logo fin) | ouverture à froid |
| Compose | `LucioleLogo(size)` (logo statique), `LucioleOpening(onDone)` (animation) | dans l'appli |

## Règles d'usage

1. **Ne pas redessiner le trait.** Toujours partir des fichiers générés. Ne pas couper la queue, ne pas fermer la bulle, ne pas séparer le combiné de la bulle.
2. **Zone de protection** : laisser autour du logo une marge au moins égale à la hauteur de l'écouteur (environ 1/6 de la largeur de la bulle).
3. **Taille minimale** : 96 px pour le logo fin. En dessous, utiliser l'icône (trait plus franc, luciole réduite à un point de lumière), lisible jusqu'à 48 px.
4. **Fond** : la version sombre sur une nuit (de `#030407` à `#141824`), la version claire sur papier. Jamais sur une photo chargée ni sur un dégradé vif.
5. **Ne pas** changer les couleurs, épaissir le trait en « tube », ajouter une ombre portée, un contour, une 3D ou un effet néon, faire pivoter le logo, l'étirer, ou changer le sens de vol.
6. **La luciole ne s'utilise pas seule** comme logo. Seule exception : un indicateur d'activité, avec la lanterne qui pulse.
7. **Le mot « Luzelle »** se place sous le logo, centré, en Cormorant Garamond. On ne le met jamais dans la bulle.

## Animation d'ouverture

`LucioleOpening.kt` (Compose), 2,54 s au total. Version validée : `docs/marque/luciole.js` (vidéo de référence produite par `video.py`).

| Temps (ms) | Ce qui se passe |
|---|---|
| 0–320 | Le logo fin du splash système s'efface ; les lucioles lointaines apparaissent. |
| 100–520 | La luciole entre par le bas à gauche, en vol, et laisse un court éclat qui s'éteint. |
| 520–1640 | Sa trace dessine la bulle puis le combiné : vitesse variable, deux courtes pauses, éclats le long du trait, persistance qui s'efface vers la queue. |
| 1640–2020 | Elle freine et se pose (élytres refermés) ; les oscillations s'amortissent et toute la trace reprend son éclat. |
| 1900, 2110 | Deux éclats de la lanterne (150 ms chacun) : le signal codé. |
| 1880–2440 | « Luzelle » s'allume au rythme des éclats (un palier au premier, la pleine lumière au second), les lettres se resserrent. |

- **On peut la passer d'un toucher**, à tout moment.
- **« Supprimer les animations »** (échelle d'animation à 0) : l'image finale s'affiche tout de suite, puis l'appli continue après 0,4 s.
- **Performances** : aucune couche floue. Le halo est fait de tampons d'un petit sprite pré-calculé, le cœur de segments `drawLine`. Tous les objets sont alloués une fois.

## Régénérer

Toute la géométrie vient de `docs/marque/geom.py`. `docs/marque/gen.py` produit :

- les SVG (`docs/marque/out/`) et `out/geom.js` ;
- l'icône adaptative et le logo du splash (VectorDrawables) ;
- le chemin `PATH` de `LucioleMark.kt`.

```bash
cd docs/marque
python3 gen.py
python3 logos.py apercus        # logo officiel PNG + planche des tailles
python3 homescreen.py apercus   # icône sur un écran d'accueil
python3 video.py apercus        # images clés + MP4 1080 × 1920, 60 i/s
python3 demo.py CHEMIN/index.html   # page de démonstration autonome
```

Ces scripts ont besoin de `rsvg-convert`, Pillow, Playwright + Chrome et ffmpeg.

`luciole.js` est le moteur de référence (canvas 2D). `LucioleMark.kt` et `LucioleOpening.kt` en sont la transcription : mêmes constantes, même échantillonnage (`PathMeasure`), même minutage. Si l'un change, il faut changer l'autre.
