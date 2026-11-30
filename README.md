<div align="center">

<img src="assets/logo.png" alt="SkyHand" width="140">

# SHMoney

*Menu de l'argent du joueur et journal de chaque mouvement d'argent avec sa source.*

<img src="https://img.shields.io/badge/Paper-26.3-f2a900?style=for-the-badge" alt="Paper 26.3"> <img src="https://img.shields.io/badge/Java-25-e76f00?style=for-the-badge" alt="Java 25"> <img src="https://img.shields.io/badge/SkyHand-Opale%20(pr%C3%A9vu)-3aa655?style=for-the-badge" alt="SkyHand Opale (prévu)">

</div>

---

## Présentation

`/money` ouvre le menu de l'argent du joueur. On y trouve son solde, la banque de son île, l'argent en attente dans ses
coffres (récolté en un clic), sa place au classement et ce qu'il a gagné aujourd'hui. Il mène aussi à la vente, à
l'hôtel des ventes, aux métiers, à la boutique, à la banque de l'île, à l'envoi d'argent et aux chèques. Quatre pages
complètent l'accueil :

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

Prévu pour : **Opale** (pas encore installé).

## Dépendances

- Obligatoire : `Vault` (et une économie)
- Optionnelles : `Essentials` (le journal), `PlaceholderAPI` (valeurs d'autres plugins dans les menus), `SHCoffres`
  (argent en attente dans les coffres et récolte), `ViaVersion` (version du client pour les dialogues)

EssentialsX est lu par réflexion (`LienEssentials`), sans dépendance à la compilation. SHCoffres (`LienCoffres`),
PlaceholderAPI (`LienPapi`) et ViaVersion (`ViaSupport`) sont chacun lus par une seule classe.

## Commandes

| Commande | Alias | Description | Permission |
|---|---|---|---|
| `/money` | `/bal` | Ouvre le menu de son argent. | `shmoney.use` |
| `/money <joueur>` | `/bal` | L'argent d'un joueur, dans le chat. | `shmoney.autres` |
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
├── <a href="src/main/resources/config.yml">config.yml</a>     base de données, journal, envoi d'argent, dialogues, sons
├── <a href="src/main/resources/menus.yml">menus.yml</a>      les pages du menu (cases, icônes, textes, actions)
├── <a href="src/main/resources/sources.yml">sources.yml</a>    les sources d'argent et quel plugin donne quelle source
└── <a href="src/main/resources/messages.yml">messages.yml</a>   messages du chat et des dialogues
</pre>

## Compilation

Java 25 et Maven :

```bash
mvn clean package
```

Le jar est généré dans `target/`. SHCoffres vient de `mvn install` dans SHCoffres.

---

<div align="center">

<sub>Développé par <b>Cry_Legende</b> pour le serveur <b>SkyHand</b> · Tous droits réservés</sub>

</div>
