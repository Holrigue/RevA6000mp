# Menu de l'app PMCA (voie 1) : quels réglages l'app peut piloter

> Inventaire du 2026-12-07 pour la refonte des menus. La maquette validée par l'utilisateur (rail vertical, 7
> catégories, Fn rapide 6×2) reste privée ; une maquette redessinée est dans
> [`assets/captures/maquette-app-menu.jpg`](assets/captures/maquette-app-menu.jpg). **Statut : LU dans les références, rien n'est mesuré sur la caméra.** Chaque
> ligne marquée « à mesurer » se confirme sur l'A6000 avec les `getSupported…()` (liste réellement acceptée).

## 1. Deux couches, deux usages
| Couche | Effet | Portée | Source |
|---|---|---|---|
| **A. Paramètres d'exécution** : `CameraEx.ParametersModifier`, `android.hardware.Camera.Parameters`, `MediaRecorder.Parameters`, `AudioManager.Parameters` | Change le réglage **tant que l'app tient la caméra** (aperçu, prise de vue, vidéo lancée par l'app) | Perdu à la sortie de l'app | OpenMemories-Framework `stubs/…/com/sony/scalar/**` (signatures du framework Sony) |
| **B. Mémoire de réglages Sony (`Backup`)** : `NativeBackup.readByte/writeByte` + `sync` | Change le réglage **du menu natif**, de façon persistante (après `sync` ; parfois un redémarrage) | Survit au redémarrage, s'applique aussi hors de l'app | recipe-lab (`Params.java`, `DEVELOPMENT.md`), testé sur A6000 |

Conséquence pour le menu de l'app :
- la couche A suffit si l'on **prend les photos et les vidéos depuis l'app** (le menu est alors l'interface de
  prise de vue elle-même) ;
- pour que le nouveau menu règle **la caméra elle-même** (comme le menu Sony), il faut la couche B. Chaque réglage
  exige un **identifiant `Backup` vérifié par différence de menu** (réglage changé dans le menu Sony, puis
  comparaison). Seuls ceux du §3 le sont à ce jour.

Garde-fous :
- La couche B écrit dans `Backup.bin`, une zone de réglages et non le firmware ; recipe-lab le fait sur A6000.
- On n'écrit qu'un identifiant vérifié, avec la valeur relue avant et un retour à l'original possible.
- Pas d'écriture sur `nflasha` (règle 1).

## 2. Couche A : ce que l'API expose (par catégorie de la maquette)
| Catégorie | Réglages (méthodes `set…`/`get…`, avec leurs `getSupported…`) |
|---|---|
| **Prise de vue** | mode d'entraînement (`DriveMode`), vitesse et nombre de la rafale, retardateur (`SelfTimer`), bracketing (`BracketMode/Order/StepPeriod`, `ExposureBracket…`, `NumOfBracketPicture`), format d'enregistrement RAW/JPEG (`PictureStorageFormat`, `RawRecMode`), taille et ratio d'image, qualité JPEG, NR pose longue (`LongExposureNR`), NR multi-prises, correction d'objectif, APS-C, prise de vue à intervalles (`IntervalRec…`), télécommande IR (`RemoteControlMode`), réduction des yeux rouges, obturateur silencieux (`isSupportedSilentShutterMode` : **à mesurer**, probablement absent sur A6000) |
| **Exposition** | vitesse (`adjust/increment/decrementShutterSpeed`), ouverture (`adjust/…Aperture`), ISO, ISO auto mini/maxi, vitesse mini en ISO auto, correction d'exposition (`Camera.Parameters`), mesure (`MeteringMode`, point, taille du spot), verrous AE/AWB, DRO (mode et niveau), HDR auto (mode et écart), correction du flash, type de flash |
| **Couleur / image** | balance des blancs (mode, température, décalages A-B et G-M, blanc personnalisé : capture et enregistrement), style créatif (`ColorMode`), contraste, saturation, netteté, gain de netteté, espace colorimétrique, effets d'image (HDR peinture, aquarelle, miniature, couleur partielle, postérisation, appareil jouet…), peau douce, `CinemaTone`/`ProColorMode` (**à mesurer**), table gamma étendue et matrice RGB (déjà utilisées par recipe-lab) |
| **MAP** | mode AF (`AutoFocusMode`), zone AF (`FocusAreaMode`, point flexible et taille), suivi (`TrackingFocus`), détection des visages, loupe de MAP (`PreviewMagnification…`, durée de la loupe en MF), AF rapide, maintien de la MAP, décalage de MAP (`shiftFocusPosition` : déjà utilisé pour le focus stacking) |
| **Vidéo** | `MediaRecorder.Parameters` : taille, cadence, **débit** (`setVideoEncodingBitRate`), format de sortie, ratio, code temporel et user bit, enregistrement en boucle ; stabilisation vidéo (`MovieAntiHandBlur…`). **À mesurer** : l'A6000 accepte-t-il un enregistrement lancé par l'app, et quelles valeurs de débit ? Sans lien avec la piste RAM du débit, qui vise l'encodeur du mode natif. |
| **Audio** | `AudioManager.Parameters` : micro activé, niveau de référence, réduction du bruit du vent, volume, bip |
| **Réseau** | déjà dans l'app : serveur web, FTP/NTP (couche app, pas de l'API caméra) |
| **Configuration** | `ScalarProperties` : modèle et version du firmware (lecture) ; `TimeUtil` : date et heure ; affichage (`avio.DisplayManager` : sortie HDMI, rotation) ; le reste du menu Configuration natif n'a pas d'équivalent dans l'API → couche B ou rien |

## 3. Couche B : identifiants `Backup` déjà vérifiés (recipe-lab, A6000)
| Réglage | Identifiant(s) |
|---|---|
| Style créatif, contraste, saturation, netteté, n° de profil d'image | `0x01070175`, `0x01070178`, `0x01070187`, `0x0107018a`, `0x0107031c` |
| Balance des blancs : mode, température, A-B, G-M (et copies par mode) | `0x01070019`, `0x01070018`, `0x01070017`, `0x01070016` (+ `0x0107067e/7f`, `0x01070682/83`) |
| Effet d'image | `0x010706f1` |
| Correction d'exposition (et copie appliquée) | `0x010700b8`, `0x01070c7f` |
| DRO : mode et niveau | `0x01070104`, `0x01070775` |
| Format d'enregistrement, qualité JPEG (et copies) | `0x01070013`, `0x01070014` (+ `0x01070aa9`, `0x01070aaa`) |

Tout autre réglage persistant du menu (ISO, mode AF, zone AF, entraînement, réglages vidéo, Configuration…) demande
d'abord sa propre différence de menu.

## 4. Proposition d'ordre
1. **Mesure sur la caméra (lecture seule)** : une page de diagnostic de l'app appelle tous les `getSupported…()` et
   `is…Supported()` du §2, puis les enregistre sur la carte SD. On obtient ainsi la liste réelle de ce que l'A6000
   accepte. **Construite le 2026-12-07** (voir §5) : à essayer dans l'émulateur, puis sur la caméra.
2. Menu de l'app sur la **couche A** pour les catégories Prise de vue, Exposition, Couleur et MAP (photo prise
   depuis l'app). À valider dans l'émulateur, puis sur la caméra.
3. Couche B, un réglage à la fois, en commençant par ceux du §3. Chaque nouvel identifiant passe par une différence
   de menu sur la caméra, avec l'accord de l'utilisateur.

## 5. Page de diagnostic : `GET /api/diag/supported`
- **Où la trouver.** Dans l'app, après connexion par PIN : lien « Réglages acceptés (lecture) » de la page
  Télécommande, ou l'adresse `/api/diag/supported`. Une copie est écrite sur la carte, dans
  `REVA/SUPnnnnn.JSN` (à côté du journal ; noms 8.3 obligatoires, voir ci-dessous).
- **Ce qui est lu.** `Camera.Parameters` et `CameraEx.ParametersModifier`, par réflexion. Le code appelle seulement
  les méthodes publiques sans argument dont le nom est une lecture : `getSupported…`, `isSupported…`,
  `is…Supported`, `getMax…`, `getMin…`, `get…`, `is…`. Il ajoute la chaîne brute `Camera.Parameters.flatten()`.
- **Ce qui n'est jamais fait.** Aucun `set…`, aucun `setParameters`, aucun `start…`, `stop…` ou `try…`, aucune
  méthode à argument. Les tests vérifient ces exclusions avec une fausse classe. L'ouverture de la caméra est
  ponctuelle, comme pour la lecture de la vitesse.
- **Non couvert.** `MediaRecorder.Parameters` et `AudioManager.Parameters`, qui exigent un enregistreur ouvert.
- **Format.** JSON `reva-supported-1` : modèle, firmware, notes, puis par section `supported`, `limits` et
  `current`, chaque lecture donnant sa valeur ou son erreur, puis `raw`.
- **Code.** `pmca-app/src/com/reva6000mp/diag/SupportProbe.java` (Java pur, testé),
  `CameraExCapture.supportedJson()`, route dans `WebServer`.

### Règle de la carte : noms 8.3 seulement (mesuré dans l'émulateur, 2026-12-07)
La carte est montée par le FUSE Sony « FuFsys » (`fuse.FuFsys`), pas en vfat direct.
- Il n'accepte que des noms **8.3** : 8 caractères au plus, une extension de 3. La casse est convertie en majuscules.
- Un nom long échoue en ENOENT (« No such file or directory ») : `supported-1.json` et `sup1.json` échouent,
  `SUP00001.JSN` réussit.
- FuFsys est du code du firmware Sony : on attend la même règle sur la caméra (**inférence, non mesurée**).

À reprendre ailleurs dans l'app, **non corrigé à ce jour** :
- ~~`REVA/sync.conf`, `REVA/sync.state` et son `.tmp`~~ : **renommés** en `REVA/SYNC.CFG`, `REVA/SYNC.STA` et
  `SYNC.TMP` (accord de l'utilisateur, 2026-12-07). À vérifier sur la caméra quand la sync y sera essayée.
- `IspInjector` (`reva_gamma_orig.bin`…) n'est branché nulle part pour l'instant.
