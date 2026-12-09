# triangle-jvm

Jonathan Shewchuk's [Triangle](https://www.cs.cmu.edu/~quake/triangle.html)
mesh generator for Java — constrained quality Delaunay triangulation of a
planar straight-line graph (PSLG) with holes and regions — behind a small
facade, both as a pure-Java port, on Java 8 and on Java 25, and through four
bindings to the native C library: JNA, JNI, and SWIG, and FFM on Java 25.

The pure-Java mesher is a **port of Triangle that produces native Triangle's
mesh exactly**: for the same input and switches, the same vertices, triangles,
segments, attributes, and neighbours, in the same order, bit for bit. A
consumer whose regression baselines come from native Triangle can switch to it
without new baselines. Being a modified version of Triangle, it is under
Triangle's license (see [Licensing](#licensing)).

Targets **Java 8**, except the Java 25 port and the FFM binding, which need
Java 25. Build with
Gradle (`gradlew`). The build compiles the JNI and SWIG bindings' DLLs and the
native libraries of `natives`, so besides JDKs 8 and 25 it needs:

- the C Triangle repository on its `light` branch, with the branch
  `original-fixes`, at `../triangle-c` by default (`-PtriangleDir=<path>`
  names another checkout);
- the Rust port's repository, at `../triangle-rust` by default
  (`-PtriangleRustDir=<path>` names another checkout), and Cargo on the
  `PATH`;
- Git on the `PATH`;
- Visual Studio or its Build Tools, with the x64 C++ compiler and a Windows
  SDK (the build finds them with `vswhere`);
- SWIG on the `PATH`.

The build is split into subprojects:

| Subproject | Artifact | What it holds |
|---|---|---|
| `api` | `triangle-api` | the mesher interface, the input and output types, `TriangleMeshers`, the decorators, the contracts, and their tests |
| `ports/java8` | `triangle-java8` | the pure-Java port of Triangle |
| `ports/java25` | `triangle-java25` | the same port rewritten in Java 25's language features |
| `bindings/jna`, `bindings/jni`, `bindings/swig` | `triangle-jna`, `triangle-jni`, `triangle-swig` | the bindings to native Triangle |
| `bindings/ffm` | `triangle-ffm` | the FFM binding to native Triangle, on Java 25 |
| `natives` | — | the native libraries the bindings are to be tested against: C original, C light, and Rust |
| `fixtures` | — | the inputs and golden meshes the tests share |
| `matrix` | — | the tests that compare the meshers (`ExactMatchTest`, `DifferentialTest`, …), with the Java 25 port's in `src/java25Test`, and the benchmarks |

Only the API, the port, and the bindings are published, each as a Java 8
library in the group `com.example.placeholder`, except `triangle-java25` and
`triangle-ffm`, Java 25 libraries. A consumer depends on the
implementation it wants; that brings `triangle-api` with it.
`TriangleMeshers.javaMesher()` and the other implementation factories find
their class on the classpath and throw `IllegalStateException` if its artifact
is missing. The conventions the subprojects share, and the MSBuild helper of
the native builds, are in the included build `build-logic`.

---

## Quick start

```java
import com.example.placeholder.triangle.*;

TriangleMesherInput in = new TriangleMesherInput();
in.pointList   = new double[]{0,0, 1,0, 1,1, 0,1};   // x0,y0,x1,y1,...
in.numberOfPoints = 4;
in.segmentList = new int[]{0,1, 1,2, 2,3, 3,0};      // boundary
in.segmentMarkerList = new int[]{1,1,1,1};
in.numberOfSegments = 4;
in.minAngleDegrees = 20;                             // quality bound (0 = off)
in.quiet = true;

TriangleMesher mesher = TriangleMeshers.javaMesher();   // or .jnaMesher() etc.
TriangleMesherOutput out = mesher.mesh(in);
```

```
./gradlew check     # predicates, contracts, the port against native Triangle, bindings
```

---

## The facade

The consumer depends only on the `com.example.placeholder.triangle` package:

- **`TriangleMesher`** — the single entry point: `mesh(input) -> output`.
- **`TriangleMesherInput` / `TriangleMesherOutput`** — plain-data DTOs
  (interleaved primitive arrays). They are both the natural Java model and the
  marshalling boundary for the native bindings.
- **`TriangleMeshers`** — factory: `javaMesher()`, `java25Mesher()`,
  `jnaMesher()`, `jniMesher()`, `swigMesher()`, `ffmMesher(Path)`,
  `validating(...)`, `differential(...)`, `comparing(...)`.

Output triangles are linear (three corners). **Neighbour-slot convention:**
`neighborList[3*i + j]` is the triangle across the edge *opposite corner `j`* of
triangle `i`, or `-1` on a boundary. Global triangle order is not part of the
contract; this per-triangle slot alignment is.

---

## Architecture

```
com.example.placeholder.triangle            facade: TriangleMesher, DTOs, TriangleMeshers,
                             MeshContractException, DivergenceHandler
  .predicate                 Predicates       (robust orient2d / incircle)
  .contract                  MeshValidator    (the 6 structural invariants)
  .impl                      decorators, failure capture, shared native support
      ValidatingTriangleMesher         decorator: validate every output
      DifferentialTriangleMesher       decorator: run two, require the same output
      ComparingTriangleMesher          decorator: run two, compare as meshes
      NativeTriangle                   switches + failures, shared by bindings
      NativeLibraryLoader              loads the JNI and SWIG DLLs from their jars,
                                       or from a file a system property names
    .java                    pure-Java mesher: the port of Triangle (ports/java8)
      JavaTriangleMesher               adapter to Triangle
      Triangle, TriangleException      the port's entry point and its errors
      DivConq, Segments, Carve, Refine, …  one class per module of Triangle
    .java25                  the same port in Java 25's language features (ports/java25)
      Java25TriangleMesher             adapter to Triangle
    .jna                     JNA binding to native Triangle (bindings/jna)
      JnaTriangleMesher                JNA adapter to triangle.dll
      TriangulateIO, TriangleLibrary   JNA struct + binding
    .jni                     JNI binding to native Triangle (bindings/jni)
      JniTriangleMesher                JNI adapter to trianglejni.dll
      TriangleJni                      native methods (src/main/c)
    .swig                    SWIG binding to native Triangle (bindings/swig)
      SwigTriangleMesher               SWIG adapter to triangleswig.dll
      (generated)                      TriangleSwig, TriangulateIo, … (src/main/swig)
    .ffm                     FFM binding to native Triangle (bindings/ffm, Java 25)
      FfmTriangleMesher                FFM adapter to a DLL loaded by path
      TriangulateIo, TriangleLibrary   struct layout + downcall handles
```

Everything above `.java` is in `api`.

Everything is layered so each piece is validated **before** the next is built:

1. **`Predicates`** — the exact sign of the orient2d and incircle determinants,
   computed with `BigDecimal` (`new BigDecimal(double)` is exact). A wrong sign
   yields invalid topology, not merely a different mesh, so this is the
   foundation. Validated against `contract/predicates.txt` (298 cases, including
   near-degenerate ones that defeat naive `double`).

2. **`MeshValidator`** — checks any mesh against the six structural invariants
   the consumer depends on, using the robust predicates:
   1. topological validity (manifold, non-degenerate, consistent orientation);
   2. neighbour-slot semantics;
   3. constrained Delaunay (empty circumcircle off segments);
   4. segment recovery (every output segment is a real edge);
   5. holes & regions (no triangle covers a hole point; region attribute
      constant across non-segment edges);
   6. quality (minimum angle ≥ the requested bound).
   It is **dual-use**: the decorators call it at runtime; the tests call it as
   the acceptance oracle.

3. **The meshers** — see below.

4. **The decorators** — `ValidatingTriangleMesher` (throws on a contract
   violation; a canary), `DifferentialTriangleMesher` (runs a primary and a
   reference, and reports a primary mesh that violates the contract or is not
   the reference's output value for value), and `ComparingTriangleMesher`
   (compares two meshes as meshes, ignoring order). These are the migration
   machinery.

---

## The implementations

### `JavaTriangleMesher` — the pure-Java port

A Java translation of Triangle 1.6, reduced to a library, by way of a Rust port
of the same reduced Triangle. It keeps Triangle's algorithms — divide-and-conquer
Delaunay triangulation with alternating cuts, segment insertion by flips, hole
carving, and Delaunay refinement with off-centres and the
Miller–Pav–Walkington exemption — and also everything else that decides the
output: the order of every floating-point operation, Shewchuk's adaptive exact
predicates, the order in which mesh items are allocated, recycled and visited,
and the random numbers point location draws. So it produces native Triangle's
mesh, value for value. [docs/architecture.md](docs/architecture.md) explains
how, and where the guarantee ends.

The adapter checks the input with `InputValidator` and asks the port for the
mesh with the same switches the native bindings use (`NativeTriangle`), so its
output equals theirs field for field. Where native Triangle returns an error
status, the port throws `TriangleException` with the same status, and the
adapter reports it like the bindings do.

Like the Rust port, it triangulates and writes its output on several threads
(as many as the machine has processors; the `T` switch of `Triangle.triangulate`
limits them) without changing the result. Refinement runs on one thread.

The port's entry point, `Triangle.triangulate(switches, input)`, can also be
called directly with any of the reduced Triangle's switches.

### `Java25TriangleMesher` — the pure-Java port on Java 25

The same port, rewritten in the language features of Java 9 to 25, in
`ports/java25`. Its algorithms, the order of its floating-point operations,
and the order in which it allocates and visits mesh items are the Java 8
port's, so it gives the same mesh; what changes is how the code says it:

- the input, the output, and the switches are records (`Triangle.Input` is
  built with `Input.of(points)` and `with…` methods), and so are the values
  the algorithms hand each other, such as a point location's result and
  handle, a circumcentre, and the vertex arrangement;
- the C library's result codes are enums, `TriangleException`'s status
  among them, which exhaustive switches take apart;
- the pools, the sort keys, and the pending random seed are sealed
  hierarchies;
- the threads come from `Thread.ofPlatform()`, and patterns, `var`,
  switch expressions, and unnamed variables replace casts and boilerplate.

The arithmetic keeps its explicit primitive types, so no `var` changes
whether a value is an `int` or a `double`. `TriangleMeshers.java25Mesher()`
returns it; it needs Java 25. On Java 25 it is as fast as the Java 8 port on
the same JVM (JMH, 2026-12-09: within 5% in every scenario, and equal on the
geometric mean), and about 9% faster than the Java 8 port on Java 8, the
JVM's gain.
### `JnaTriangleMesher` — JNA adapter

Marshals the input DTO into native memory, calls the native `triangulate()`
(loaded by JNA from the vendored `triangle.dll`), copies the mesh back, and frees
Triangle's allocations with `trifree`. The DLL is the library-only build from
the triangle repository's `light` branch, whose `triangulate()` returns a status
instead of ending the process. The adapter checks the input with
`InputValidator` first; if Triangle still reports an error, it throws with
Triangle's description (`tristrerror`) and captures the input like any other
meshing failure. Several threads may mesh at once: the light build keeps no
global state.

`TriangleMeshers.jnaMesher(Path)` loads another build of Triangle with the
same C interface from a file instead, such as the Rust port's
`triangle-rust.dll`. Meshers of different libraries can be used side by side
in one JVM.

### `JniTriangleMesher` — JNI adapter

The same call through hand-written JNI glue
(`bindings/jni/src/main/c/trianglejni.c`): it hands the input arrays to
`triangulate()` and copies Triangle's output straight into the output DTO's
fields. The glue is built once for each build of Triangle the bindings are
tested against, linked to its static library: `trianglejni-c-original.dll`,
`trianglejni-c-light.dll`, and `trianglejni-rust.dll`.

### `SwigTriangleMesher` — SWIG adapter

The same call through classes SWIG generates from
`bindings/swig/src/main/swig/TriangleSwig.i`: Java fills a `TriangulateIo`
struct with C arrays and calls `triangulate()` much as the JNA adapter does.
The interface adds functions that copy whole arrays across JNI, rather than
one element per call. SWIG runs once, on C light's `triangle.h`; its C wrapper
is built once for each build of Triangle, linked to its static library:
`triangleswig-c-original.dll`, `triangleswig-c-light.dll`, and
`triangleswig-rust.dll`.

### `FfmTriangleMesher` — FFM adapter (Java 25)

The same call through Java 25's Foreign Function and Memory API, written by
hand: `TriangulateIo` lays out `struct triangulateio` (the same in all three
builds of Triangle), and `TriangleLibrary` links to `triangulate`, `trifree`,
and `tristrerror` in a DLL loaded by path, as `jnaMesher(Path)` does. Each call
copies the input into memory of its own arena, so several threads may mesh at
once, and meshers of different libraries can be used side by side in one JVM.
It bundles no build of Triangle: `TriangleMeshers.ffmMesher(Path)` always names
one. The JVM warns about the FFM API's restricted methods unless it is started
with `--enable-native-access=ALL-UNNAMED`.

All four bindings check the input the same way, ask Triangle for the same
mesh with the same switches (`NativeTriangle`), and report failures the same
way, so their outputs are equal field for field; `BindingCellTest` checks
that. The JNI and SWIG jars bundle the glue linked to C light under
`win32-x86-64/`, as `trianglejni.dll` and `triangleswig.dll`, as the JNA jar
bundles `triangle.dll`; `NativeLibraryLoader` copies each to a directory under
`java.io.tmpdir` named by its hash and loads it from there. The system
properties `triangle.jni.library` and `triangle.swig.library` name another glue
DLL to load instead. A JVM binds the `native` methods to the first glue it
loads, so the choice holds for the whole JVM.

How fast each binding is, measured with `./gradlew jmh` (Java 8, 2 forks,
2026-12-08):

- **JNA and JNI** are within about 10% of each other, JNI ahead on refinement
  and JNA on construction. Separately linked DLLs often differ that much in
  code layout alone, so neither binding is faster.
- **SWIG** is 5–30% slower than JNA, and 74% slower on the 50,000-point lattice
  (`cdt-grid-50k`: 72 ms against 41 ms). Its array typemaps copy each array
  several times, but that copying should cost only a few milliseconds, so the
  size of the gap is not yet explained.

---

## Migration strategy

The pure-Java mesher and the native bindings are interchangeable behind
`TriangleMesher`, and produce the same output: `ExactMatchTest` compares the
port with native Triangle array for array on several thousand inputs, and
`DifferentialTest` runs every scenario and a seeded fuzz of random PSLGs
through `differential(javaMesher(), jnaMesher())`. A safe rollout:

1. Route the consumer through `TriangleMesher` / `TriangleMeshers`.
2. Ship on `jnaMesher()` — works today, battle-tested.
3. Shadow-test with `differential(javaMesher(), jnaMesher())` on real inputs.
   The strict handler throws if the Java mesh violates the contract or differs
   from the native one in any value; a custom `DivergenceHandler` can log
   instead (`onContractDivergence`, and `onOutputDivergence` for a valid mesh
   that differs).
4. Switch to `javaMesher()` for a pure-JVM result — no native dependency, and
   the regression baselines still hold.

To compare meshes as meshes, use
`TriangleMeshers.comparing(primary, reference)`. It validates both
outputs and compares exact point coordinates, triangle connectivity and region
attributes, boundary segments and markers, and adjacency, ignoring node,
triangle, segment and corner ordering. Signed zero coordinates are equivalent.
Different valid refinements or diagonals are reported as differences. It suits
a mesher that numbers its output differently, which the Java mesher no longer
does.

The two-argument form throws `MeshContractException` on contract violations or
mesh differences and captures the input using the existing failure-capture
settings. To collect or log differences and keep the primary output, supply a
handler:

```java
TriangleMesher mesher = TriangleMeshers.comparing(
        TriangleMeshers.javaMesher(), TriangleMeshers.jnaMesher(),
        differences -> differences.forEach(System.err::println));
```

Both meshers run sequentially on the same input. `differential(...)` continues
to report only when the primary mesh violates the contract.

---

## Vendored artifacts and their provenance

These come from the `light` branch of the reduced C Triangle reference
repository and must be regenerated there if `triangle.c` changes:

| File(s) | Source | Used by |
|---|---|---|
| `bindings/jna/src/main/resources/win32-x86-64/triangle.dll` | MSBuild, `build\Release\triangle.dll` | `JnaTriangleMesher` (JNA) |
| `fixtures/src/main/resources/contract/predicates.txt` | `predicate_oracle.c` | `PredicatesTest` |
| `fixtures/src/main/resources/meshes/*.txt` | `golden_runner.c` (final) and `phase_runner.c` (`.delaunay`, `.cdt`) | `ContractTest`, `PhaseValidationTest` |

The mesh files are validated **structurally** (by `MeshValidator`). They exist
to prove `MeshValidator` is a correct oracle at each phase; the port is
compared with native Triangle directly, by `ExactMatchTest`.

The JNI and SWIG DLLs are not vendored: every build compiles the glue and
links it to each backend's static library from `natives` (the tasks
`triangleJniCOriginal`, `triangleJniCLight`, `triangleJniRust`, and the
same three `triangleSwig` tasks, after `generateSwig`).

`./gradlew :natives:assemble` builds the three native libraries the bindings
are tested against, each from its sibling checkout, into
`natives/build/natives/<backend>`: the DLL `triangle-<backend>.dll`, the
static library `triangle-<backend>.lib`, and the `triangle.h` it was built
with. All three link the Microsoft runtime statically.

| Backend | Built from |
|---|---|
| `c-original` | Triangle 1.6 as Shewchuk wrote it, with only the bug fixes a test run needs: the `triangle-c` commit `-PtriangleOriginalRef` names (by default the branch `original-fixes`), taken from Git with `git archive`, so the checkout stays on `light` and its uncommitted changes are left out |
| `c-light` | the working tree of `triangle-c`, with its own MSBuild projects |
| `rust` | the working tree of `triangle-rust`, with `cargo build --release` and its own `.cargo\config.toml` (`RUSTFLAGS` is ignored) |

`original-fixes` is `main` (Triangle 1.6 nearly untouched) with these
changes: `triangulate()` returns `TRIANGLE_OK`, or `TRIANGLE_ERROR` where the
original ended the process, leaking what the call allocated; `tristrerror()`
is exported, as from the other two; and three inputs no longer crash it: every
vertex in one place, collinear vertices with `c`, `q`, or `a` but without `p`,
and a segment with an endpoint at a duplicate vertex. It still keeps global
state, so only one thread at a time may call it.

`NativeLibrariesTest` (`./gradlew :natives:test`) loads each DLL and
triangulates a few points with it. The bindings are tested with all three.
The subprojects pass the libraries and the glue to each other as variants
told apart by a backend attribute (`build-logic`'s `Natives.kt`).

`win32-x86-64` is JNA's resource prefix for 64-bit Windows. For other platforms,
build the corresponding shared libraries and place them under the matching
prefix (`linux-x86-64`, `darwin-aarch64`, …); `NativeLibraryLoader` also needs
to learn that prefix.

---

## Tests

`./gradlew check` runs the tests of every subproject (`./gradlew test` runs
all but the binding cells), among others:

- `PredicatesTest` — predicate signs vs the oracle (298).
- `ContractTest` — `MeshValidator` against known-good meshes, plus a teeth-test
  per invariant (a broken mesh must be rejected).
- `PhaseValidationTest` — Delaunay / CDT phase meshes satisfy their phase
  contract.
- `ExactMatchTest` — the port against native Triangle by JNA, on several
  thousand inputs under more than forty switch strings: the same status, and
  every count and output array bit for bit; then the same cases again on 2 to
  16 threads. `./gradlew exactTest -PexactFilter=<text>` runs only the cases
  whose name contains the text. It, `JavaTriangleMesherTest`,
  `BindingCellTest`, and `DifferentialTest` are in `matrix`.
- `JavaTriangleMesherTest` — the adapter: every scenario and regression
  fixture is contract-valid and equal to the JNA mesh. `PredicatesTest`,
  `DivConqTest`, `SegmentsTest`, `CarveTest`, `QualityTestTest`,
  `CircumcenterTest`, `BehaviorTest`, and `MeshTest` test the port's modules.
- `BindingCellTest` — one cell of the test matrix: the JNA, JNI, SWIG, or FFM
  pipeline end to end with C original, C light, or Rust, on every scenario and
  regression fixture, whose mesh must be contract-valid and the Java port's
  field for field, and, except with C original, on many threads at once. JNI
  and SWIG can't load two glue DLLs in one JVM, so each cell is a `Test` task
  of its own in `matrix`, such as `jnaCOriginalTest`, `jniCLightTest`, or
  `swigRustTest`: twelve in all. The three FFM cells (`ffmCOriginalTest`, …)
  run the same test classes on Java 25. `./gradlew cellTests` runs them all.
  `JnaTriangleMesherTest`, `JniTriangleMesherTest`, `SwigTriangleMesherTest`,
  and `FfmTriangleMesherTest` check each binding's raw failure status.
- `DecoratorsTest`, `DifferentialTest` — the decorators and the
  java-vs-JNA fuzz, which requires identical output.
- `Java25ExactMatchTest` and `Java25TriangleMesherTest` — the Java 25 row of
  the matrix, written in Java 25 in `matrix`'s `java25Test` suite and run on
  Java 25: the Java 25 port against native Triangle on `ExactMatchTest`'s
  cases, bit for bit, single- and multi-threaded; and through the mesher API,
  every scenario and regression fixture gives the native mesh and the Java 8
  port's, also from many virtual threads at once. `-PexactFilter` applies to
  it too. `ports/java25` has the same module tests as `ports/java8`.

`ScenarioFixtures` holds the shared input scenarios (a port of the C
`scenarios.c`); `MeshDump` parses the vendored reference meshes. Both are in
`fixtures`, with the files they read; `FixtureFiles` lists its `.poly` inputs,
which other subprojects see in its jar.

---

## Benchmarks

`./gradlew jmh` runs the JMH benchmarks of the Java mesher and all three native
bindings on Java 8, and writes the results to `matrix/build/jmh.json` as well as
the console. `./gradlew jmh25` runs them on Java 25 with the Java 25 port as
well, into `matrix/build/jmh25.json`.
`./gradlew bench` runs a java-vs-JNA micro-benchmark (`light` / `heavy`
synthetic suites, or a directory of captured `.poly` inputs, relative to the
repository's root):

```
./gradlew bench --args="heavy"
./gradlew bench --args="fixtures/src/main/resources/inputs/regression"
```

`./gradlew bench25` takes the same arguments and runs on Java 25, adding the
Java 25 port's time and its ratio to the Java 8 port's.

The captured corpus (real consumer + fuzz inputs, all at the q=33 bound that drove
the refinement work) is catalogued — by geometry — in
[its README](fixtures/src/main/resources/inputs/regression/README.md).

---

## Limitations & possible follow-ups

- **Performance.** In JMH (Java 8, six cores, 2026-12-08), against native
  Triangle through JNA, the Java mesher triangulates 50,000–500,000 points in
  0.4–0.6× native's time, because its divide and conquer runs on several
  threads; refinement, which runs on one thread in both, takes 1.3× native's
  time on meshes of 150,000 to 1,500,000 triangles and 1.4–2.2× on small ones.
  The full table is in [docs/architecture.md](docs/architecture.md). The
  earlier mesher's performance work is kept, as history, in
  [docs/refinement-performance.md](docs/refinement-performance.md).
- **Angle bounds other than 20° and 33°.** The bound goes through `cos`, and
  Java's `StrictMath.cos` matches MSVC's for those two angles but differs by
  one unit in the last place for about 4% of the others, where the mesh may
  then differ from native Triangle's.- **A global (non-regional) area bound** is not part of the API (per-region max
  area *is* honoured).
- **Native platforms** other than Windows x64 need their shared libraries built:
  JNA's vendored, the JNI and SWIG ones by the build. The Java mesher needs
  none.

---

## Licensing

The pure-Java meshers (`com.example.placeholder.triangle.impl.java` and
`impl.java25`) are a modified version of Jonathan Shewchuk's **Triangle**,
translated into Java, and stay under Triangle's copyright and license: free for private, research, and
institutional use; source and object code of a modified version must be freely
available without charge; distribution as part of a commercial system only by
direct arrangement with the author.
[`TRIANGLE_LICENSE.txt`](TRIANGLE_LICENSE.txt) gives its notice of
modifications and the header of `triangle.c` in full.

The bundled native builds of Triangle (`triangle.dll`, `trianglejni.dll`, and
`triangleswig.dll`) and the Triangle-generated test data are under the same
license. The rest of the source here is original work.
[`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) lists what comes from
Triangle; the jars of the port and the bindings carry it and
`TRIANGLE_LICENSE.txt` under `META-INF`.