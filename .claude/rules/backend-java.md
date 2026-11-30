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
- `CAST(:param AS uuid)` avec `NamedParameterJdbcTemplate` — jamais `::uuid` (non supporté par le driver de paramètres nommés).

## Paramètres nuls et empreintes de journal (3.2.2)

- Un paramètre objet d'une méthode ou d'un constructeur public, que le corps déréférence (appel de méthode, accès à un champ, parcours, `Map.of`/`Set.of`/`List.of`), est refusé nul à l'entrée par `Objects.requireNonNull(x)` : la règle PMD `ParametreObjetSansRequireNonNull` (`java/pmd-ruleset.xml`) échoue sinon. Un paramètre comparé à `null` dans le corps est déjà traité ; celui qui accepte réellement `null` sans être comparé porte `@SuppressWarnings("PMD.ParametreObjetSansRequireNonNull")` et un commentaire de motif. Contrôleurs Spring exclus (Bean Validation).
- Jamais `String.hashCode()` comme empreinte de journal : `core.EmpreinteJournal.empreinteDe(valeur)` (SHA-256 tronqué à 64 bits, `absente` si nulle). Ce n'est pas un pseudonyme : une adresse connue se retrouve par essai.
