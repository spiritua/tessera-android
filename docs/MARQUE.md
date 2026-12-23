# Marque Luciole

## Nom

**Luciole**, le même nom en français et en anglais. On l'écrit toujours avec une majuscule, sans article dans le logo (« Luciole », pas « La Luciole ») et sans traduction (pas de « Firefly »).

> Les textes de l'appli, la documentation et les textes légaux portent désormais le nom Luciole (anciennement Tessera) ; les identifiants techniques gardent l'ancien nom (voir `docs/NOM.md`). Ce document couvre la marque : logo, icône, splash et animation d'ouverture.

## Sens

Une luciole émet un **code lumineux que seul son partenaire sait lire** : chaque espèce a sa séquence d'éclats, et seul le partenaire y répond. Aucun autre insecte de la nuit ne la comprend. Luciole fait la même chose : un message n'a de sens que pour la personne à qui il est destiné.

Le logo raconte cette idée : **le vol de la luciole dessine la conversation**. Sa traînée lumineuse trace d'un seul trait une bulle de conversation, puis s'enroule vers l'intérieur et devient un combiné de téléphone. La luciole se pose au bout du trait, la lanterne allumée. Dans l'animation d'ouverture, cette lanterne émet **deux éclats**, le signal codé.

## Le dessin

- **Un seul trait continu.** La pointe de la queue de la bulle (en bas à gauche) remonte par le côté gauche, fait le tour de la bulle dans le sens horaire, puis le bas de la bulle s'enroule vers l'intérieur comme un cordon et trace le contour du combiné. Le trait se referme sur la pastille du micro.
- **La bulle** est un rectangle très arrondi (rayon 21/74), avec une queue courte qui part vers le bas à gauche. C'est la famille de formes « fiabilité » de la charte.
- **Le combiné** est incliné à 45° : écouteur en haut à droite, micro en bas à gauche, dos légèrement bombé, tangentes continues (aucun angle vif).
- **La luciole** est vue de dessus, stylisée et sobre : pronotum sombre liseré d'**or ancien**, élytres sombres avec un reflet, ailes de vol en verre, et une lanterne (l'abdomen) vert-jaune chaud avec un halo. Au repos, elle s'écarte légèrement du trait (58°), comme au moment de l'envol, la lanterne posée sur l'extrémité.
- **La couleur suit le trait** : jade sur la queue et la bulle, puis passage au vert luciole pendant l'enroulement. Le combiné est donc éclairé par la luciole.
- **Repère commun** : le viewport 108 × 108 de l'icône adaptative. Le logo tient dans un cercle de rayon 32 centré (zone de sécurité de 33 dp). Le trait fait 2,56 unités et la luciole 13,4 unités de long.

## Couleurs

| Rôle | Couleur | Usage |
|---|---|---|
| Fond | `#0A0C0B` | fond sombre, icône, splash |
| Jade | `#2ED3A0` | trait (queue + bulle), début de l'enroulement |
| Vert luciole | `#D2F27A` | combiné, fin du trait |
| Lanterne | `#FCFFE4` → `#E2F97A` → `#A9DE5E` | abdomen de la luciole |
| Halo | `#F0FFAA` (62 %) → 0 | lueur de la lanterne |
| Cœur chaud | `#FCFFDE` | filet lumineux au cœur du trait, près de la tête (animation) |
| Or ancien | `#D8BE7A` | liseré du pronotum (seule touche d'or) |
| Encre | `#1E2724` | corps de la luciole |
| Jade foncé | `#11896A` | trait de la version sur fond clair |
| Texte | `#F3F5F4` | mot « Luciole » sur fond sombre |

Le rouge `#FF6B6E` n'apparaît jamais dans la marque : il reste réservé au danger.

## Typographie

Le mot « Luciole » est composé en **Instrument Serif** (Regular), la police des titres de l'appli. Dans l'animation, il fait 44 sp et se place sous le logo.

## Versions

| Version | Fichier | Quand l'utiliser |
|---|---|---|
| Sombre (avec halo) | `docs/marque/out/logo-sombre.svg` | version principale, sur fond sombre |
| Claire | `docs/marque/out/logo-clair.svg` | fonds clairs (documents, site), sans halo sur le trait |
| Monochrome | `docs/marque/out/logo-monochrome.svg` | une seule couleur (gravure, tampon, icône thématique) ; ailes retirées pour rester lisible |
| Icône adaptative | `app/src/main/res/drawable/ic_launcher_{foreground,background,monochrome}.xml` | lanceur Android, `ic_launcher` et `ic_launcher_round` |
| Splash Android 12+ | `values-v31/themes.xml` → `windowSplashScreenAnimatedIcon` = avant-plan de l'icône | ouverture à froid |
| Compose | `LucioleLogo(size)` (logo statique), `LucioleOpening(onDone)` (animation) | dans l'appli |

## Règles d'usage

1. **Ne pas redessiner le trait.** Toujours partir des fichiers générés. Ne pas couper la queue, ne pas fermer la bulle, ne pas séparer le combiné de la bulle : le trait unique est l'idée même du logo.
2. **Zone de protection** : laisser autour du logo une marge au moins égale à la hauteur de l'écouteur (environ 1/6 de la largeur de la bulle).
3. **Taille minimale** : 48 px (ou 24 dp) pour le logo complet. En dessous, la luciole n'est plus qu'un point lumineux. C'est accepté pour l'icône, mais on n'utilise pas le logo seul à moins de 24 px.
4. **Fond** : la version sombre sur fonds sombres (de `#070908` à `#1C1F1E`), la version claire sur fonds clairs. Jamais sur une photo chargée ni sur un dégradé vif.
5. **Ne pas** changer les couleurs, ajouter une ombre portée, un contour, une 3D ou un effet « néon » plus fort, faire pivoter le logo, l'étirer, ou changer le sens de vol de la luciole.
6. **La luciole ne s'utilise pas seule** comme logo. Seule exception : un indicateur d'activité, avec la luciole qui pulse.
7. **Le mot « Luciole »** se place sous le logo, centré, en Instrument Serif. On ne le met jamais dans la bulle.

## Animation d'ouverture

`LucioleOpening.kt` (Compose), 2,15 s au total :

| Temps (ms) | Ce qui se passe |
|---|---|
| 0–260 | Le logo du splash système s'éteint et reste en filigrane (10 %). |
| 140–440 | La luciole entre par le bas à gauche et vole jusqu'à la pointe de la queue. |
| 440–1400 | Sa traînée trace la bulle puis le combiné (`PathMeasure.getSegment`, accélération puis freinage). La queue s'estompe légèrement (jusqu'à 35 %), avec un filet chaud près de la tête. |
| 1400–1560 | Le trait reprend son éclat et la luciole se pose (envol de 58°). |
| 1440–1610, 1650–1820 | Deux éclats de la lanterne : le signal codé. |
| 1620–1980 | « Luciole » apparaît en Instrument Serif. |

- **On peut la passer d'un toucher**, à tout moment.
- **« Supprimer les animations »** (échelle d'animation à 0) : l'image finale s'affiche tout de suite, puis l'appli continue après 0,4 s.
- **Enchaînement avec le splash** : sur Android 12 et plus, le splash système affiche le logo statique (avant-plan de l'icône, 288 dp). L'animation dessine sur un canevas de 288 dp au même endroit : le logo du splash semble s'éteindre, puis la luciole le rallume. Avant Android 12, il n'y a pas de splash et l'animation part directement du filigrane.
- **Halo** : `BlurMaskFilter` (accéléré par le GPU à partir d'Android 9). Sur Android 8, le halo est fait de traits larges et transparents.

## Régénérer

Toute la géométrie vient de `docs/marque/geom.py`. `docs/marque/gen.py` produit :

- les SVG (`docs/marque/out/`) ;
- les trois VectorDrawables de l'icône ;
- le bloc de constantes de `LucioleMark.kt` (chemin, épaisseur, fractions de couleur).

```bash
cd docs/marque
python3 gen.py
python3 logos.py apercus
python3 homescreen.py apercus
python3 video.py apercus
```

`logos.py`, `homescreen.py` et `video.py` font les aperçus. Ils ont besoin de `rsvg-convert`, Pillow, Playwright + Chrome et ffmpeg.

`luciole.js` est le moteur de référence (canvas 2D) qui a produit la vidéo d'aperçu. `LucioleMark.kt` et `LucioleOpening.kt` en sont la transcription ligne à ligne : si l'un change, il faut changer l'autre.
