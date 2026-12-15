---
paths:
  - "java/**/*.java"
---

# Conventions Java

- Identifiants en français (`nombreUtilisateurs`, `calculerTotal`).
- Logging : SLF4J, jamais `System.out`.
- Commentaires : jamais de référence à un numéro de ticket — le commentaire sert le code et le projet, pas l'historique de sa résolution ; les tickets sont référencés dans les messages de commit et les PR, jamais dans le code source.
- Nommage tests : `<methode>_<scenario>_<resultatAttendu>`.

## Tests

- `mvn -f java/pom.xml clean test -pl core,sources,web -am` (unitaires — nécessite Docker, `AdminServiceIntegrationTest`/`SalleRepositoryIntegrationTest` montent un vrai PostgreSQL via Testcontainers).
- `mvn -f java/pom.xml clean test -pl worker -am` (requiert Docker, Testcontainers — exécute aussi ses propres migrations Flyway pour de vrai en test, contrairement à la prod).
- Toujours `mvn -f java/pom.xml clean test -pl <modules> -am` — `mvn test` sans `clean` peut masquer une vraie erreur de compilation cross-module via le cache incrémental. `java/core` doit être `mvn install`é localement avant des tests ciblés sur `sources`/`worker`/`web` en isolation.
- Jamais `-DskipTests`.

## Pièges de session récurrents

- Le hook de formatage post-Edit strip les imports inutilisés au moment exact de l'Edit — ne jamais ajouter un import dans un Edit séparé de son usage (l'un avant que l'usage existe, l'un après sans le réajouter).
- `@Autowired` explicite dès qu'une classe Spring a plus d'un constructeur.
- `CAST(:param AS uuid)` avec `NamedParameterJdbcTemplate` par convention : Spring 7.1.0 laisse `::type` intact (`:v::uuid` devient `?::uuid`, mesuré avec `NamedParameterUtils`), et le code contient déjà `role::text`.

## Paramètres nuls et empreintes de journal (3.2.2)

- Un paramètre objet d'une méthode ou d'un constructeur public, que le corps déréférence (appel de méthode, accès à un champ, parcours, `Map.of`/`Set.of`/`List.of`), est refusé nul à l'entrée par `Objects.requireNonNull(x)` : la règle PMD `ParametreObjetSansRequireNonNull` (`java/pmd-ruleset.xml`) échoue sinon. Un paramètre comparé à `null` dans le corps est déjà traité ; celui qui accepte réellement `null` sans être comparé porte `@SuppressWarnings("PMD.ParametreObjetSansRequireNonNull")` et un commentaire de motif. Contrôleurs Spring exclus (Bean Validation).
- Jamais `String.hashCode()` comme empreinte de journal : `core.EmpreinteJournal.empreinteDe(valeur)` (SHA-256 tronqué à 64 bits, `absente` si nulle). Ce n'est pas un pseudonyme : une adresse connue se retrouve par essai.

## JDBC, Spring et conception

- **Paramètres nommés** : écrire `CAST(col AS type)` et `CAST(:param AS type)` (convention de lisibilité, voir plus haut) ; une comparaison d'enum est `col = CAST(:param AS mon_enum)`, jamais un `String` nu contre une colonne enum. `IN (:ids)` contre une colonne `uuid` reçoit une `List<UUID>` ou un `Set<UUID>`, jamais `.map(UUID::toString)` (`uuid = character varying`). Un test qui ne seed aucune ligne réelle avant ce `DELETE` ne prouve rien.
- **Requête modifiée ou ajoutée dans un job** : la chronométrer sur la copie de prod du dev (`.claude/scripts/acces.local.sh dev psql fichier.sql`, `\timing on`, `SET statement_timeout`), version d'origine puis nouvelle ; les tests Java ne voient pas les volumes (une fonction de fenêtre sur une jointure est passée de 3,8 s à plus de 280 s). Préférer filtrer ou compter en Java. Déclencher les jobs un par un, en attendant la fin de chacun (`fetch_jobs.derniere_exec`).
- **Cycle de beans** : une classe `@Configuration` qui porte un bean d'infrastructure très partagé (`ObjectMapper`, `RestClient`, `NamedParameterJdbcTemplate`) et une dépendance de constructeur risque un cycle (`BeanCurrentlyInCreationException`, invisible des tests sans `@SpringBootTest` complet) : extraire le bean dans une `@Configuration` sans constructeur. Seul le déploiement dev, avec lecture des logs de démarrage, le révèle.
- **Constructeur de plus de 7 arguments environ** : sous-records cohérents (`LieuBrut`, `InfosVente`) ou constructeur nommé, fabrique de test plutôt qu'un constructeur de commodité ; migrer les appelants, jamais une surcharge pour éviter de toucher les tests.
- **Courbe EC P-256** : `new ECGenParameterSpec("secp256r1")`, jamais `prime256v1` (`Unknown curve name` avec Temurin).
- **`addResourceHandler("/prefix/**")`** : Spring ne concatène que la partie après le préfixe ; l'emplacement pointe dans le dossier `prefix/` du classpath (`/css/**` vers `classpath:/static/css/`), sinon 404.
- **Taille des classes** : plafonds du projet 500 lignes et 30 méthodes (`java/checkstyle.xml`), garde-fou d'une règle de responsabilité (un nom concis, une seule raison de changer). Mesurer (`wc -l`) toute classe que l'on grossit et extraire dès qu'une deuxième responsabilité apparaît, avant d'approcher 500.
- **Pas de duplication** : avant d'écrire une classe, un script ou une constante, chercher dans tous les modules, `scripts/` et le front. Un contrat partagé a une seule définition (`exploitation-commun`) ; une règle métier se calcule côté serveur, le front ne la recopie pas.
- **Un correctif se cherche partout** : chercher le motif problématique dans tout le dépôt avant de clore (un correctif appliqué à une page et pas à sa jumelle).
- **Commentaires** : hors Javadoc, 2 lignes au plus, seulement le pourquoi intemporel ; ticket et contexte vont dans le commit et la PR.
- **Tests** : un code qui lit un artefact ou une API externe a une fixture réelle capturée telle quelle ou un garde-fou en CI sur l'artefact produit ; pour systemd, `su` et les redémarrages, un essai réel sur le dev. Nouvel endpoint, commande ou affichage : ses tests dans le même commit. Une garantie d'exposition (« cette route n'existe pas en prod ») se teste sur le vrai mécanisme (chaîne d'autorisations réelle, vérifiée par mutation), puis se constate par la réponse HTTP réelle de la prod.
