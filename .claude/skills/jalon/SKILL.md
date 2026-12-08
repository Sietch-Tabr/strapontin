---
name: Jalon
description: >
  Implémente un jalon de bout en bout : vérification des tickets, mises à jour de dépendances,
  analyse validée par l'utilisateur, code par groupes commités, tests complets, déploiement dev,
  déclenchement des 13 jobs Quartz, console navigateur, revue, documentation et PR.
when_to_use: >
  Invoquer dès qu'un message commence par "Tickets du jalon X.Y.Z à implémenter" ou par
  "/jalon X.Y.Z". La version du jalon est celle indiquée dans ce message.
---

Jalon à implémenter : la version donnée dans le message qui t'invoque.

## Garde-fous de conduite (ordre et traçabilité)

- **Tout sur le disque** : le plan, l'avancement et les décisions s'écrivent dans la mémoire (`todo.md`) dès qu'ils existent, et s'actualisent à chaque commit, à chaque fin de revue et à chaque décision de l'utilisateur, jamais seulement à la fin. Le chemin du registre (ci-dessous) et la prochaine étape y figurent : une compaction du contexte ne doit rien faire perdre.
- **Registre unique des constats** : un fichier `registre-constats.md` du scratchpad, tableau `| id | source | statut | preuve |` (statuts : `ouvert`, `corrigé`, `ticketé`, `décision`). Les revues, les jobs, l'E2E et la console y écrivent directement, sans fichiers de verdict séparés. `sh scripts/verifier-registre.sh <registre>` doit passer (zéro ouvert, chaque ligne close avec sa preuve) avant le gel du code et avant la PR.
- **Ordre d'exécution** : étapes 1 à 11, puis la revue (étape 18) et la correction de ses constats, registre vide, décisions de l'utilisateur posées en un seul `AskUserQuestion` groupé, **gel du code**, puis étapes 12 à 17, 19 et 20. La PR n'est jamais créée, même en brouillon, avant la fin de la chaîne.
- **Gel du code** : après le gel, tout changement de code ou de configuration renvoie au début de la chaîne de vérification (build, déploiement, jobs, E2E, console). Un constat trouvé après le gel est consigné au registre et traité avant de relancer une seule chaîne complète.
- **Budget Ticketmaster** : avant la première passe de jobs, afficher le quota restant (`TM_QUOTA_JSON`), le coût d'une passe et le nombre de passes prévues, et obtenir l'accord de l'utilisateur. Après un changement de code, ne rejouer que les jobs touchés, sans Ticketmaster sauf accord explicite.
- **Comprendre avant de corriger** : avant de modifier une garde, un filtre ou une requête existants, lire ses appelants et chercher pourquoi il existe (`git log -S`, graphe), puis écrire d'abord le test qui échoue.
- **Périmètre** : un écart préexistant hors des tickets du jalon est corrigé s'il est trivial, sinon ticketé via `/ticket` après validation ; jamais de refonte de tests ou de code hors périmètre sans décision de l'utilisateur.

Terminé = run final de tests à zéro échec (chiffre exact), 13 jobs sur 13 sans erreur, console navigateur propre (session utilisateur et admin), PR créée.

1. Invoque le skill check-deps (mode jalon).
2. Vérifie en ligne les tickets du jalon (`gh issue view N --comments`) : titre, corps ET commentaires. Si un ticket décrit une anomalie de données en prod à corriger, recherche systématiquement s'il existe aussi un moyen de la corriger par le code (cause racine), même si le ticket ne le demande pas, et remonte ce point dans l'analyse de l'étape 5.
3. Commentaires dans le code : 2 lignes maximum, le pourquoi seulement, aucune référence à un ticket, à un jalon ni à leur résolution. Le commentaire sert au code et au projet, pas à ta mémoire.
4. Périmètre : ne modifie que ce qui sert les tickets du jalon. Tout écart repéré en route est corrigé dans la foulée s'il est trivial, sinon ticketé via `/ticket`.
5. Analyse, résume-moi ce que tu vas faire, puis attends mon go avant tout code. Après mon go, écris le plan et l'avancement par étape dans la mémoire, sur le disque, aussitôt et mis à jour à chaque commit et à chaque décision, puis code sur une nouvelle branche.
6. Bump `<revision>` pour correspondre au jalon si ce n'est pas déjà fait, en premier commit. Les mises à jour de dépendances de check-deps (étape 1) vont dans un deuxième commit distinct.
7. Commits :
   - au fur et à mesure, au minimum un commit par groupe ou phase cohérente, jamais un unique commit final, même si les changements s'imbriquent entre tickets ;
   - commits automatiques autorisés par l'utilisateur sur ce projet, sans proposer le message ni redemander : dès que le groupe est validé sur le dev (étape 13) et que les tests concernés passent ; le commit de bump et les commits de documentation n'attendent pas (le push de la branche et la PR restent soumis aux étapes 19 et 20) ;
   - documentation et wiki mis à jour à chaque commit ; le wiki est un dépôt séparé (`../strapontin-wiki`), commité et poussé indépendamment.
8. Mets à jour le changelog utilisateur.
9. Crée et mets à jour les tests (Java, Vitest, E2E).
10. Règle de rigueur, valable pour toute la suite (tests, warnings, jobs, console navigateur) : aucune erreur ni aucun warning n'est présumé préexistant ni excusé par une cause externe (rate-limit, ressource partagée...). Diagnostique toujours la cause racine réelle (jamais une hypothèse non vérifiée), corrige le code ou l'environnement, puis reboucle jusqu'à un résultat strictement propre.
11. Docker Desktop (Mac) n'est ouvert qu'au besoin : le démarrer (`open -a Docker`) et attendre `docker info` avant le premier usage (build Maven avec tests, suite de tests, `analyse-dependances.sh`, E2E si concerné), puis le quitter (`osascript -e 'quit app "Docker"'`) dès qu'aucune étape ne le requiert plus, comme le LXC dev. Ne pas le laisser ouvert entre deux phases sans usage prévu.
12. Lance la suite complète avec le skill `/test` (Java, Vitest, E2E) en appliquant l'étape 10, jusqu'à un run unique de bout en bout à zéro échec. Le run final doit suivre le gel du code (voir les garde-fous) : toute correction invalide les runs précédents. Rapporte le chiffre exact (passed/failed/skipped) de ce run final.
13. Déploie sur le LXC dev avec `/deploy-dev`. Avant, démarre le LXC dev (VMID 114) s'il est arrêté (`pct start 114`, via `.claude/scripts/acces.local.sh`).
14. Après déploiement, déclenche tous les jobs Quartz planifiés, y compris les nocturnes, avec `declencher-jobs-dev.sh` (ne pas réécrire la boucle), pour détecter une erreur SQL ou applicative qui ne se manifeste qu'à l'exécution réelle. Un par un, jamais en parallèle (Ticketmaster limite à 2 jobs simultanés avant 429), pour chacun des 13 types : fetch:artistes:batch, fetch:region, fetch:salles:all, fetch:sites-salles, purger:concerts, purger:salles, purger:artistes, purger:logs-admin, revoquer:admins, recalculer:matches, notifier:digest, reconciliation:nocturne, suivi:cycles-jobs. Vérifie `logs_admin`, `fetch_jobs` et `journalctl` après chaque job et rapporte « N examinés sur 13 ». Restent exclus du dev, car ils envoient des e-mails ou des push : notifier:version, gerer:comptes-inactifs, gerer:invites-expires.
15. Vérifie toutes les erreurs et warnings de la console navigateur (Playwright MCP ou Safari MCP) sur les pages impactées par le jalon, en session utilisateur (`e2euser`) ET en session admin (`e2eadmin`), pas seulement via les tests automatisés.
16. Si une anomalie apparaît aux étapes 12, 14 ou 15 : applique l'étape 10, corrige, redéploie (étape 13), puis recommence les étapes 12 à 15 jusqu'à un passage propre. Si la même anomalie résiste après 5 cycles diagnostic-correction, ou si la correction suppose un choix qui me revient, arrête-toi et expose le diagnostic.
17. Une fois les vérifications terminées, arrête le LXC dev (`pct stop 114`, via `.claude/scripts/acces.local.sh`) et quitte Docker Desktop si aucune autre session de travail n'est prévue dans l'immédiat.
18. Revue en contexte neuf, à faire avant le gel du code et avant l'étape 12, par les agents selon les fichiers touchés : `code-reviewer` (toujours), `sql-reviewer` (migrations ou requêtes), `frontend-reviewer` (Vue, CSS, JS), `security-reviewer` (JDBC, authentification, secrets). Chaque constat entre au registre ; corrige selon l'étape 10 jusqu'à registre vide. Les arbitrages qui reviennent à l'utilisateur (périmètre, choix d'architecture, écart assumé) se posent ensemble, en un seul `AskUserQuestion`, dès la fin de la revue et avant le gel du code.
19. Mets à jour CLAUDE.md, la mémoire (`todo.md`, `MEMORY.md` : jalon courant, tickets fermés), la roadmap et le wiki (dépôt séparé, commit indépendant). Avant d'ajouter la doc, vérifie qu'aucun lot précédent n'a été oublié dans la roadmap et l'historique. L'analyse OSV (`bash scripts/analyse-dependances.sh local`) et le contrôle de cohérence de la documentation se font dans `/pre-pr` (étapes 6 et 7) : toute exception OSV datée se propose avant la PR, jamais après le merge.
20. Vérifie le registre (`sh scripts/verifier-registre.sh`), puis crée la PR avec `/pre-pr` : `Closes #N` répété devant chaque ticket du jalon, dans le corps (`--body-file`).

Compte rendu final : tableau étape par étape avec la preuve de chacune (commande exécutée et résultat obtenu), chiffre exact du run final de tests, « N examinés sur M » pour les jobs.

Termine le compte rendu par ce rappel : « PR créée. Relis-la, puis lance `/cloture-jalon` quand tu veux merger et clôturer le jalon. » Ne lance jamais `/cloture-jalon` toi-même : merge, déploiement prod, tag et release restent à ton déclenchement.
