# Technologies utilisées dans ReviewBot

Ce document résume, pour chaque technologie du projet, **ce qu'elle fait dans ReviewBot**,
**l'essentiel pour écrire du code avec**, et **où trouver la documentation officielle**.
Les exemples viennent du code du projet.

| Technologie | Version | Rôle dans ReviewBot |
|---|---|---|
| Java | 27 | langage du back-end |
| Maven | 3.8+ (wrapper `./mvnw`) | compilation, dépendances, lancement |
| Spring Boot | 4.1.1 | serveur web, injection des dépendances, configuration |
| JDBC / `JdbcClient` | Spring 7 | accès à la base de données |
| DuckDB | 1.5.5.1 | base de données (un seul fichier) |
| Jackson | 3 | lecture et écriture du JSON |
| springdoc-openapi | 3.2.1 | documentation Swagger de l'API |
| JUnit | 6 | tests unitaires |
| llama.cpp (`de.kherud:llama`) | 4.1.0 | LLM local (Qwen2.5-Coder-3B) |
| React + TypeScript | 19 | interface web |
| React Router | 8 | navigation entre les pages du front |
| Tailwind CSS | 4 | style du front |
| Vite | 8 | compilation du front |
| bubblewrap (`bwrap`) | — | sandbox pour lancer Maven sur le code des PR |
| PMD, Checkstyle, SpotBugs, Javadoc, JaCoCo | voir § 13 | analyses statiques et couverture |
| git | — | clone et diff des PR |

---

## 1. Java 27

**Documentation :** https://docs.oracle.com/en/java/javase/27/docs/api/

### Records (données immuables)
```java
public record Finding(String file, int line, Category category, Severity severity, String message) {
    public Finding {                       // constructeur compact : vérifications
        Objects.requireNonNull(file, "file");
    }
}
```
Un record génère le constructeur, les accesseurs (`finding.file()`), `equals`, `hashCode` et `toString`.

### `switch` qui renvoie une valeur
```java
return switch (ruleset) {
    case "Error Prone", "Multithreading" -> Category.BUG;
    case "Security" -> Category.SECURITY;
    default -> Category.STYLE;
};
```

### Pattern matching avec `instanceof`
```java
if (children.item(i) instanceof Element counter && counter.getTagName().equals("counter")) { ... }
```

### Code avant `super()` (constructeurs flexibles)
```java
public DataAPI(DataSource dataSource) {
    Objects.requireNonNull(dataSource);   // vérification AVANT super()
    this.jdbc = JdbcClient.create(dataSource);
    super();
}
```

### Streams
```java
var findings = Stream.of(testFindings, analysisFindings, llmFindings)
        .flatMap(List::stream)      // une liste de listes -> une seule liste
        .toList();

var changed = diff.lines()
        .filter(line -> line.startsWith("+++ b/"))
        .map(line -> line.substring("+++ b/".length()))
        .collect(Collectors.toSet());

var places = findings.stream()
        .sorted(Comparator.comparing(Finding::severity).thenComparingInt(Finding::line))
        .collect(Collectors.groupingBy(f -> f.file() + ":" + f.line(), LinkedHashMap::new, Collectors.toList()));
```

### `Optional` (valeur qui peut manquer)
```java
Optional<Double> coverage = JacocoReport.coverage(repo);
if (coverage.isEmpty()) { ... }
var percent = coverage.get();
```

### Threads virtuels et synchronisation
```java
Thread.ofVirtual().name("thread" + i).start(this::loop);

synchronized (lock) {
    while (jobs.isEmpty()) {
        lock.wait();           // libère le verrou et attend un notify()
    }
}
```

### Lancer un programme externe (sans shell)
```java
var builder = new ProcessBuilder(List.of("git", "clone", "--quiet", "--", url, "."))
        .directory(dir.toFile())
        .redirectErrorStream(true);        // stderr mélangé à stdout
var process = builder.start();
if (!process.waitFor(5, TimeUnit.MINUTES)) {
    process.destroyForcibly();
}
```
Chaque argument est un élément de la liste : pas de shell, donc pas d'injection de commande.

### Fichiers (`java.nio.file`)
```java
var dir = Files.createTempDirectory("reviewbot-");
Files.writeString(path, text);
var lines = Files.readAllLines(path);
Files.exists(path);
project.relativize(Path.of("/tmp/x/src/main/java/A.java"));   // -> src/main/java/A.java
```

### Expressions régulières
```java
private static final Pattern REMARK = Pattern.compile("(/\\S+\\.java):(\\d+): (?:warning|error): (.+)");
var m = REMARK.matcher(line);
if (m.find()) {
    var file = m.group(1);   // 1re parenthèse capturante
}
```

### Client HTTP (appels aux API GitHub, GitLab, Bitbucket)
```java
var request = HttpRequest.newBuilder(URI.create("https://api.github.com/repos/" + repo + "/issues/" + num + "/comments"))
        .header("Authorization", "Bearer " + token)
        .POST(HttpRequest.BodyPublishers.ofString(json))
        .build();
var response = client.send(request, HttpResponse.BodyHandlers.ofString());
response.statusCode();
```

### Lire un XML (rapports PMD, Checkstyle, SpotBugs, JaCoCo)
```java
var factory = DocumentBuilderFactory.newInstance();
factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); // contre les attaques XXE
var files = factory.newDocumentBuilder().parse(report.toFile()).getElementsByTagName("file");
var file = (Element) files.item(0);
file.getAttribute("name");
```

---

## 2. Maven

**Documentation :** https://maven.apache.org/guides/

### Commandes utiles
| Commande | Effet |
|---|---|
| `./mvnw compile` | compile `src/main/java` |
| `./mvnw test` | compile et lance les tests de `src/test/java` |
| `./mvnw test -Dtest=SchemaTest` | lance une seule classe de test |
| `./mvnw spring-boot:run` | lance ReviewBot |
| `./mvnw spring-boot:run -Dskip.installnodenpm -Dskip.npm` | lance ReviewBot sans recompiler le front |
| `./mvnw clean` | supprime `target/` |
| `mvn -o ...` | mode hors ligne (aucun téléchargement) |
| `mvn -q ...` | n'affiche que les erreurs |
| `mvn groupe:artefact:version:but` | lance le but d'un plugin sans le déclarer dans le `pom.xml` |

### Arborescence imposée
```
src/main/java/        code
src/main/resources/   application.yaml, schema.sql, checkstyle.xml, static/ (front compilé)
src/test/java/        tests
target/               fichiers générés (classes, rapports)
```

### Ajouter une dépendance (`pom.xml`)
```xml
<dependency>
    <groupId>org.duckdb</groupId>
    <artifactId>duckdb_jdbc</artifactId>
    <version>1.5.5.1</version>
</dependency>
```
Les starters Spring Boot n'ont pas besoin de `<version>` : le parent `spring-boot-starter-parent` la fixe.

---

## 3. Spring Boot 4

**Documentation :** https://docs.spring.io/spring-boot/ et https://docs.spring.io/spring-framework/reference/

### Contrôleur REST
```java
@RestController
public class DashboardController {
    private final DataAPI data;

    public DashboardController(DataAPI data) {      // injection par le constructeur
        this.data = data;
    }

    @GetMapping("/api/repositories/{id}")
    public ResponseEntity<RepositoryDetail> repository(@PathVariable long id) {
        return ResponseEntity.of(data.repository(id));   // Optional vide -> 404
    }

    @PostMapping("/api/webhooks/{platform}")
    public ResponseEntity<Void> reception(@PathVariable String platform,
                                          @RequestBody byte[] body,
                                          @RequestHeader HttpHeaders headers) { ... }
}
```

| Annotation | Rôle |
|---|---|
| `@GetMapping`, `@PostMapping`, `@PatchMapping`, `@DeleteMapping` | associe une méthode à une URL et un verbe HTTP |
| `@PathVariable` | morceau de l'URL (`{id}`) |
| `@RequestBody` | corps de la requête (JSON converti en objet, ou `byte[]` brut) |
| `@RequestHeader` | en-têtes HTTP |
| `@Valid` | applique les contraintes du record reçu, ex. `record LoginRequest(@NotBlank String password)` |

### Réponses HTTP
```java
ResponseEntity.ok(objet);            // 200 + JSON
ResponseEntity.accepted().build();   // 202
ResponseEntity.noContent().build();  // 204
ResponseEntity.notFound().build();   // 404
ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();  // 401
```

### Beans et configuration
```java
@Configuration
public class WebhookConfig {
    @Bean(initMethod = "start", destroyMethod = "stop")    // appelées au démarrage et à l'arrêt
    public ReviewWorker reviewWorker(ReviewQueue queue, @Value("${review.worker.count}") int count, ...) {
        return new ReviewWorker(queue, count, ...);
    }
}
```
Spring crée chaque bean **une seule fois** et le passe aux constructeurs ou méthodes `@Bean` qui le demandent.

### `application.yaml` et variables d'environnement
```yaml
review:
  github:
    token: ${REVIEWBOT_GITHUB_TOKEN:}     # valeur de la variable, vide si absente
  auth:
    password-hash: ${REVIEWBOT_PASSWORD_HASH}   # obligatoire : sans elle, l'application ne démarre pas
```
Lecture dans le code : `@Value("${review.github.token}") String token`.

### Gestion des erreurs
```java
@RestControllerAdvice
public class WebhookExceptionHandler {
    @ExceptionHandler(InvalidPayloadException.class)
    public ResponseEntity<Void> handleInvalidPayload(InvalidPayloadException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).build();
    }
}
```

### Intercepteur (vérifie la connexion avant chaque appel `/api/**`)
```java
registry.addInterceptor(authInterceptor)
        .addPathPatterns("/api/**")
        .excludePathPatterns("/api/auth/login", "/api/webhooks/**");
```

---

## 4. JDBC avec `JdbcClient`

**Documentation :** https://docs.spring.io/spring-framework/reference/data-access/jdbc/core.html

```java
var jdbc = JdbcClient.create(dataSource);

// INSERT qui renvoie l'id créé
long id = jdbc.sql("INSERT INTO review(id_pr, head_sha) VALUES (?, ?) RETURNING id_review")
        .params(idPr, headSha).query(Long.class).single();

// SELECT d'une seule valeur, peut-être absente
Optional<Long> idRepo = jdbc.sql("SELECT id_repo FROM repository WHERE platform = ? AND name_repo = ?")
        .params(platform.name(), name).query(Long.class).optional();

// SELECT de plusieurs lignes, transformées en records
List<AnalysisView> analyses = jdbc.sql("SELECT tool_test, status FROM analysis WHERE id_review = ?")
        .param(idReview)
        .query((rs, i) -> new AnalysisView(rs.getString("tool_test"), rs.getString("status")))
        .list();

// UPDATE
jdbc.sql("UPDATE review SET status = ? WHERE id_review = ?").params("FINISHED", id).update();
```

| Méthode | Résultat |
|---|---|
| `.single()` | exactement une ligne (sinon exception) |
| `.optional()` | `Optional` vide si aucune ligne |
| `.list()` | `List` de toutes les lignes |
| `.update()` | nombre de lignes modifiées |

**Toujours des `?`** pour les valeurs, jamais de concaténation : sinon, injection SQL.
`rs.getInt(...)` renvoie `0` si la colonne est `NULL` : on vérifie avec `rs.wasNull()` juste après.

---

## 5. DuckDB

**Documentation :** https://duckdb.org/docs/

- Base dans **un seul fichier** (`REVIEWBOT_DB_PATH`, par défaut `reviewbot.duckdb`).
- **Un seul programme** à la fois peut ouvrir le fichier (verrou). Erreur `lock` = une autre instance de ReviewBot tourne encore.
- `schema.sql` est exécuté à chaque démarrage (`spring.sql.init.mode: always`) avec `CREATE TABLE IF NOT EXISTS` : **une table qui existe déjà n'est pas modifiée**. Après un changement de `schema.sql`, supprimer le fichier de la base (`rm -f ~/reviewbot.duckdb ~/reviewbot.duckdb.wal`) ou faire un `ALTER TABLE`.

### SQL utilisé dans le projet
```sql
CREATE SEQUENCE IF NOT EXISTS id_review_seq START WITH 1 INCREMENT BY 1;

CREATE TABLE IF NOT EXISTS review(
    id_review BIGINT PRIMARY KEY DEFAULT nextval('id_review_seq'),
    id_pr BIGINT REFERENCES pull_request(id_pr) NOT NULL,
    verdict TEXT CHECK(verdict IN ('APPROVED', 'NEEDS_CHANGES', 'BLOCKING')),
    head_sha TEXT CHECK(regexp_matches(head_sha, '^[0-9a-f]{7,40}$')) NOT NULL,
    created_at TIMESTAMP DEFAULT NOW(),
    UNIQUE(id_pr, head_sha)
);

ALTER TABLE review ADD COLUMN duree_secondes INTEGER;   -- ajouter une colonne

-- compter avec un filtre
SELECT COUNT(*) FILTER (WHERE verdict = 'BLOCKING') AS blocking FROM review;

-- garder une seule ligne par groupe (la plus récente)
SELECT * FROM review QUALIFY ROW_NUMBER() OVER (PARTITION BY id_pr ORDER BY created_at DESC) = 1;
```

Consulter la base à la main : `duckdb ~/reviewbot.duckdb` (ReviewBot arrêté), puis `SELECT * FROM review;`.

---

## 6. Jackson 3 (JSON)

**Documentation :** https://github.com/FasterXML/jackson

- Paquets **`tools.jackson.*`** (Jackson 2 utilisait `com.fasterxml.jackson.*`).
- Les **annotations** restent dans `com.fasterxml.jackson.annotation`.
- `JacksonException` est **non vérifiée** (pas besoin de `throws`).

```java
JsonMapper mapper = ...;                                   // fourni par Spring (bean)

// objet -> JSON (GithubCommenter)
String json = mapper.writeValueAsString(Map.of("body", text));

// JSON -> record (GithubWebhook) : le record décrit seulement les champs utiles du payload
var payload = mapper.readValue(body, GithubPullRequestPayload.class);

// JSON -> tableau de records (CodeReviewer, réponse du LLM)
var findings = List.of(mapper.readValue(answer, Finding[].class));
```

| Annotation | Effet |
|---|---|
| `@JsonIgnoreProperties(ignoreUnknown = true)` | ignore les champs JSON inconnus |
| `@JsonUnwrapped` | met les champs d'un objet à plat dans le JSON parent |
| `@JsonProperty("nom")` | change le nom d'un champ dans le JSON |

Les records Java sont convertis en JSON automatiquement : un composant = un champ.

---

## 7. OpenAPI / Swagger (springdoc)

**Documentation :** https://springdoc.org/

- Page interactive : **http://localhost:8080/swagger-ui.html**
- Description brute : http://localhost:8080/api-docs

```java
@Tag(name = "Dashboard", description = "Lecture des dépôts, reviews et problèmes")
@Operation(summary = "Détail d'un dépôt", description = "Nom, plateforme et statistiques des verdicts.")
@ApiResponse(responseCode = "200", description = "Dépôt trouvé")
@ApiResponse(responseCode = "404", description = "Dépôt inconnu")
@GetMapping("/api/repositories/{id}")
public ResponseEntity<RepositoryDetail> repository(@Parameter(description = "id_repo") @PathVariable long id) { ... }
```

---

## 8. JUnit 6

**Documentation :** https://docs.junit.org/

```java
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VerdictTest {
    @Test
    void blockingSiUnProblemeBloque() {
        var finding = new Finding("A.java", 1, Category.BUG, Severity.BLOCKING, "bug");
        assertEquals(Verdict.BLOCKING, Verdict.of(List.of(finding)));
    }

    @Test
    void fichierNullRefuse() {
        assertThrows(NullPointerException.class,
                () -> new Finding(null, 1, Category.BUG, Severity.BLOCKING, "bug"));
    }
}
```

| Élément | Rôle |
|---|---|
| `@Test` | méthode de test |
| `@BeforeEach` / `@AfterEach` | lancée avant / après chaque test |
| `@TempDir Path dir` | dossier temporaire neuf, supprimé après le test |
| `assertEquals(attendu, obtenu)` | égalité |
| `assertTrue(...)`, `assertFalse(...)` | condition |
| `assertThrows(Exception.class, () -> ...)` | le code doit lancer cette exception |

Lancer : `./mvnw test`, ou le triangle vert à côté du test dans IntelliJ.

---

## 9. llama.cpp (`de.kherud:llama`)

**Documentation :** https://github.com/kherud/java-llama.cpp

```java
var parameters = new ModelParameters()
        .setModel(modelPath)                  // fichier .gguf
        .setParallel(slots)                   // nombre de requêtes en parallèle
        .setCtxSize(4096 * slots);            // mémoire de contexte
var model = new LlamaModel(parameters);

var inference = new InferenceParameters(prompt)
        .setTemperature(0.1f)                 // basse = réponses stables
        .setNPredict(512)                     // longueur max de la réponse
        .setStopStrings("<|im_end|>");        // fin de réponse du modèle Qwen
String answer = model.complete(inference);
```
- Option JVM obligatoire : `--enable-native-access=ALL-UNNAMED` (bibliothèque native).
- Le modèle (`models/qwen2.5-coder-3b-instruct-q4_k_m.gguf`) n'est pas dans git : il se télécharge sur Hugging Face.

---

## 10. React 19 + TypeScript

**Documentation :** https://react.dev/ et https://www.typescriptlang.org/docs/

### Composant avec état
```tsx
import { useState } from "react";

export default function RepositoryPage() {
  const [verdict, setVerdict] = useState<Verdict | "">("");   // état local
  return <Select<Verdict> label="Verdict" value={verdict} onChange={setVerdict} options={toOptions(VERDICT_LABEL)} />;
}
```

### Charger des données depuis l'API
Le projet utilise le hook maison `useAsync` (`frontend/src/hooks/useAsync.ts`) :
```tsx
const reviews = useAsync(() => api.reviews(repoId), [repoId]);
if (reviews.loading) return <Loading />;
if (reviews.error !== undefined) return <ErrorMessage error={reviews.error} onRetry={reviews.reload} />;
const list = reviews.data!;
```

### Appeler le back-end
Tous les appels passent par `frontend/src/api/http.ts` :
```ts
review: (id) => request(`/api/reviews/${id}`),
flagFinding: (id, humanFlag) =>
  request(`/api/findings/${id}`, { method: "PATCH", body: JSON.stringify({ humanFlag }) }),
```
Les types du JSON attendu sont dans `frontend/src/types.ts` : ils doivent correspondre aux records de `DashboardViews.java`.

### Listes et conditions dans le JSX
```tsx
{VERDICTS.map((v) => <div key={v}>{VERDICT_LABEL[v]}</div>)}
{avg === null ? "—" : `${Math.round(avg)} %`}
```

---

## 11. React Router 8

**Documentation :** https://reactrouter.com/

```tsx
<HashRouter>                                   // URLs en /#/depots/3
  <Routes>
    <Route path="/login" element={<LoginPage />} />
    <Route path="/depots/:id" element={<RepositoryPage />} />
  </Routes>
</HashRouter>

const repoId = Number(useParams().id);         // lire :id
<Link to="/depots">← Dépôts</Link>             // lien interne
```

---

## 12. Tailwind CSS 4 et Vite

**Documentation :** https://tailwindcss.com/docs et https://vite.dev/guide/

Le style s'écrit avec des classes directement dans le JSX :

| Classe | Effet |
|---|---|
| `flex`, `grid`, `grid-cols-5`, `gap-2` | mise en page |
| `p-3`, `px-3`, `py-3`, `mt-2` | marges intérieures et extérieures |
| `text-sm`, `text-2xl`, `font-bold` | texte |
| `border`, `border-y`, `bg-…`, `text-…` | bordures et couleurs |
| `sm:grid-cols-5` | s'applique à partir d'un écran « small » |
| `hover:text-encre` | s'applique au survol |

Les couleurs du projet (`fond`, `encre`, `sourdine`, `trait`) sont définies dans `frontend/src/index.css`.

| Commande (dans `frontend/`) | Effet |
|---|---|
| `npm ci` | installe les dépendances |
| `npm run dev` | serveur de développement (rechargement automatique) |
| `npm run build` | compile le front |

---

## 13. Outils d'analyse lancés sur les PR

Tous sont lancés par `Sandbox.java` comme buts Maven, **sans modifier le `pom.xml` du projet analysé**.

| Outil | But Maven | Rapport lu | Classe |
|---|---|---|---|
| PMD 7 | `org.apache.maven.plugins:maven-pmd-plugin:3.26.0:pmd` | `target/pmd.xml` | `PmdReport` |
| Checkstyle | `org.apache.maven.plugins:maven-checkstyle-plugin:3.6.0:checkstyle` | `target/checkstyle-result.xml` | `CheckstyleReport` |
| SpotBugs | `com.github.spotbugs:spotbugs-maven-plugin:4.9.8.5:spotbugs` | `target/spotbugsXml.xml` | `SpotbugsReport` |
| Javadoc | `org.apache.maven.plugins:maven-javadoc-plugin:3.11.2:javadoc` | `target/javadoc.log` | `JavadocReport` |
| JaCoCo | `org.jacoco:jacoco-maven-plugin:0.8.15:prepare-agent` puis `:report` | `target/site/jacoco/jacoco.xml` | `JacocoReport` |
| Téléchargements | `de.qaware.maven:go-offline-maven-plugin:1.2.8:resolve-dependencies` | — | — |

**Documentation :**
PMD https://docs.pmd-code.org/ —
Checkstyle https://checkstyle.org/checks.html —
SpotBugs https://spotbugs.readthedocs.io/ —
JaCoCo https://www.jacoco.org/jacoco/trunk/doc/ —
Javadoc (doclint) https://docs.oracle.com/en/java/javase/27/docs/specs/man/javadoc.html

Nos règles Checkstyle sont dans `src/main/resources/checkstyle.xml` (liste des règles : https://checkstyle.org/checks.html).

---

## 14. bubblewrap (`bwrap`)

**Documentation :** `man bwrap`, https://github.com/containers/bubblewrap

Sandbox Linux qui isole Maven quand il compile et teste le code d'une PR.

| Option | Effet |
|---|---|
| `--ro-bind /usr /usr` | `/usr` visible en lecture seule |
| `--bind dir dir` | le projet cloné, modifiable |
| `--tmpfs /tmp` | `/tmp` vide et privé |
| `--unshare-all` | isole tout, y compris le réseau |
| `--share-net` | redonne le réseau (phase de téléchargement seulement) |
| `--die-with-parent` | tue la sandbox si ReviewBot s'arrête |
| `--chdir dir` | dossier de départ |

Linux seulement : sous Windows, ReviewBot se lance dans WSL (Ubuntu).

---

## 15. git

**Documentation :** https://git-scm.com/docs

### Utilisé par ReviewBot (`GitClient`)
```
git clone --quiet -- <url> .
git checkout --quiet <sha>
git diff origin/<branche_cible>...<sha> -- *.java
```
`A...B` = les changements de B depuis son ancêtre commun avec A (ce qu'apporte la PR).

### Pour travailler en binôme
```
git status
git pull
git add <fichiers>
git commit -m "message"
git push
git log --oneline -10
```
Ne jamais commiter `.idea/`, `*.duckdb`, `models/`, `frontend/node/`, ni un fichier contenant un token.
