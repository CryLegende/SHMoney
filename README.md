<div align="center">

<img src="assets/logo.png" alt="SkyHand" width="140">

# SHMoney

*Menu de l'argent du joueur, journal de chaque mouvement d'argent avec sa source et historique des banques d'île.*

<img src="https://img.shields.io/badge/Paper-26.3-f2a900?style=for-the-badge" alt="Paper 26.3"> <img src="https://img.shields.io/badge/Java-25-e76f00?style=for-the-badge" alt="Java 25"> <img src="https://img.shields.io/badge/SkyHand-Opale-3aa655?style=for-the-badge" alt="SkyHand Opale">

</div>

---

## Présentation

`/money` ouvre le menu de l'argent du joueur. On y trouve son solde, la banque de son île, sa place au classement, ce
qu'il a gagné aujourd'hui et ce que ses coffres en vente automatique ont versé à la banque de l'île. Il mène aussi à la
vente, à l'hôtel des ventes, aux métiers, à la boutique, à la banque de l'île, à l'envoi d'argent et aux chèques. Quatre
pages complètent l'accueil :

- **Historique** : chaque entrée et sortie d'argent avec sa source (« Vente à la boutique », « Envoyé à LAPRAI »,
  « Mobs, 32 fois »…), les plus récentes d'abord, filtre entrées / sorties ;
- **Mes gains** : par source, ce qui est entré (ou sorti) aujourd'hui, sur 7 et sur 30 jours ;
- **Gagner de l'argent** : les façons de gagner qui existent sur le serveur, choisies selon le palier du joueur ;
- **Autres monnaies** : tokens, JobsPoints, Flocons, niveau de network, et à quoi ils servent.

`/money <joueur>` (et `/bal <joueur>`) reste la ligne de chat qui donne l'argent d'un joueur.

Le journal note chaque changement de solde signalé par EssentialsX, avec le plugin qui l'a causé, retrouvé en remontant
l'appel en cours (`sources.yml` dit quelle source pour quel plugin). Les mouvements d'une même source qui se suivent sont
réunis en une ligne. Tout est écrit en MariaDB toutes les quelques secondes, hors du fil principal ; le détail est gardé
30 jours, les totaux par jour un an. Le staff a `/shmoney journal <joueur>` et `/shmoney bilan [jours]` (l'argent créé
et détruit par source sur tout le serveur).

`/pay` accepte aussi `50k`, `1,5M`, `2md` ou `50.000.000`, et demande une confirmation au-dessus d'un montant réglable
(clic sur Confirmer, ou la même commande avec `confirmer` à la fin). Le virement reste celui d'EssentialsX.

L'argent reçu par `/pay` pendant l'absence d'un joueur lui est dit à sa connexion : un titre et une ligne par joueur dans
le chat, ou rien avec `absence.message: false` (il se lit alors par `%shmoney_absence%`). Il n'est retiré de la base qu'une
fois montré : un joueur reparti avant de le voir le retrouve à sa connexion suivante.

Utilisé sur : **Opale**.

## Historique des banques d'île

Chaque dépôt et retrait réussi d'une banque d'île SuperiorSkyblock2 est noté, avec sa source :

- **un membre** (dépôt ou retrait par `/is deposit`, `/is withdraw` ou le menu de la banque) : une ligne avec sa tête,
  « Déposé par » ou « Retiré par », et ses mouvements de même sens réunis tant qu'ils se suivent à moins de 10 minutes ;
- **une vente automatique** (coffres améliorés, shops de joueurs…) : une seule ligne par jour, par source et par sens
  (« aujourd'hui de 06:02 à 14:18 », « 727 ventes », « 4 rachats »), quel que soit le nombre de dépôts ;
- **le casino** (la tête du membre qui a joué) et **le staff** (`/is admin deposit` et `withdraw`).

La source d'un dépôt fait par un autre plugin vient des mêmes règles que le journal du porte-monnaie (`sources.yml`).
`/is bank logs` (et `/money banque`) ouvre la page « Banque | Historique » : les lignes, la plus récente d'abord, un
filtre Tout / Membres / Ventes automatiques et le bilan de la banque (par source, ce qui est entré et sorti aujourd'hui,
sur 7 et sur 30 jours). Tous les membres de l'île voient la même chose. L'historique est gardé 90 jours ; au premier
démarrage, l'ancien historique de SuperiorSkyblock2 est repris une fois (hors du fil principal).

Le journal ne fait que lire : rien ici ne change l'argent d'une banque. L'écoute coûte quelques microsecondes par
mouvement (`/shmoney statut`).

## Placeholders

Avec PlaceholderAPI, pour le joueur qui regarde (`0` sans île) :

| Placeholder | Valeur |
|---|---|
| `%shmoney_solde%` | L'argent du joueur (« 2 500,50 »). |
| `%shmoney_absence%` | L'argent reçu par `/pay` pendant l'absence du joueur, en une ligne courte et colorée sans préfixe (total et nombre de joueurs), vide s'il n'y en a pas. Lu en base à la connexion, gardé jusqu'au départ. |
| `%shmoney_banque_solde%` | L'argent de la banque de son île. |
| `%shmoney_banque_limite%` | Le plafond des dépôts des membres (« illimitée » sans plafond). |
| `%shmoney_banque_jour%` | Ce que la banque a reçu aujourd'hui, toutes sources. |
| `%shmoney_banque_jour_<source>%` | Ce que la banque a reçu aujourd'hui de cette source (`coffres`, `shops`…). |
| `%shmoney_banque_jour_brut%`, `%shmoney_banque_jour_brut_<source>%` | Pareil en nombre brut (`1500.5`), pour comparer. |

Tout se lit en mémoire, sans attendre la base.

## Dépendances

- Obligatoire : `Vault` (et une économie)
- Optionnelles : `Essentials` (le journal), `PlaceholderAPI` (valeurs d'autres plugins dans les menus, placeholders
  `%shmoney_...%`), `SuperiorSkyblock2` (historique des banques d'île), `SHCoffres` (coffres du joueur), `SHSkins` (têtes
  des joueurs), `ViaVersion` (version du client pour les dialogues)

EssentialsX est lu par réflexion (`LienEssentials`), sans dépendance à la compilation. SuperiorSkyblock2 (`LienIle`, son
événement des transactions de banque lu par réflexion), SHCoffres (`LienCoffres`), SHSkins (`LienSkins`), PlaceholderAPI
(`LienPapi`, `ExpansionPapi`) et ViaVersion (`ViaSupport`) sont chacun lus par une seule classe.

## Commandes

| Commande | Alias | Description | Permission |
|---|---|---|---|
| `/money` | `/bal` | Ouvre le menu de son argent. | `shmoney.use` |
| `/money <joueur>` | `/bal` | L'argent d'un joueur, dans le chat. | `shmoney.autres` |
| `/money banque` | `/is bank logs` | L'historique de la banque de son île (commandes dans `banque.commandes`). | `shmoney.use` |
| `/shmoney journal <joueur> [lignes]` | — | Les derniers mouvements d'un joueur et ses totaux sur 30 jours. | `shmoney.admin.journal` |
| `/shmoney bilan [jours]` | — | L'argent entré et sorti de tout le serveur, par source. | `shmoney.admin.bilan` |
| `/shmoney statut` | — | Mouvements notés, coût moyen d'un mouvement, plugins sans règle, état de la base. | `shmoney.admin.statut` |
| `/shmoney reload` | — | Recharge les quatre fichiers. | `shmoney.admin.reload` |

## Permissions

| Permission | Description | Par défaut |
|---|---|---|
| `shmoney.use` | Le menu de `/money`. | `true` |
| `shmoney.autres` | `/money <joueur>`. | `true` |
| `shmoney.admin` | Toutes les sous-commandes de `/shmoney`. | `op` |
| `shmoney.admin.reload` | Recharger les fichiers. | `op` |
| `shmoney.admin.journal` | Voir le journal d'un joueur. | `op` |
| `shmoney.admin.bilan` | Voir le bilan du serveur. | `op` |
| `shmoney.admin.statut` | Voir l'état du journal. | `op` |

## Configuration

Fichiers par défaut, avec des valeurs d'exemple. Cliquez sur un fichier pour l'ouvrir :

<pre>
plugins/SHMoney/
├── <a href="src/main/resources/config.yml">config.yml</a>     base de données, journal, banques d'île, envoi d'argent, dialogues, sons
├── <a href="src/main/resources/menus.yml">menus.yml</a>      les pages du menu (cases, icônes, textes, actions)
├── <a href="src/main/resources/sources.yml">sources.yml</a>    les sources d'argent et quel plugin donne quelle source
└── <a href="src/main/resources/messages.yml">messages.yml</a>   messages du chat et des dialogues
</pre>

## Compilation

Java 25 et Maven :

```bash
mvn clean package
```

Le jar est généré dans `target/`. SHCoffres et SHSkins viennent de `mvn install` dans leurs dossiers, l'API de
SuperiorSkyblock2 du dépôt Maven de BG Software.

---

<div align="center">

<sub>Développé par <b>Cry_Legende</b> pour le serveur <b>SkyHand</b> · Tous droits réservés</sub>

</div>
