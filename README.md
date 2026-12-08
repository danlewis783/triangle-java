# triangle-java

A pure-Java reimplementation of the subset of Jonathan Shewchuk's
[Triangle](https://www.cs.cmu.edu/~quake/triangle.html) mesh generator that our
consumer uses — constrained quality Delaunay triangulation of a planar
straight-line graph (PSLG) with holes and regions — behind a small facade, with
the native C library available as an interchangeable fallback through any of
three bindings: JNA, JNI, and SWIG.

The goal is **contract equivalence, not byte-for-byte reproduction**: the
consumer needs *a* valid mesh with the right structure, so this produces a valid
constrained-Delaunay quality mesh that need not match Triangle's exact vertex
numbering, triangle order, or Steiner-point placement.

Targets **Java 8**. Build with Gradle (`gradlew`). The build compiles the JNI
and SWIG bindings' DLLs, so besides the JDK it needs:

- the C Triangle repository on its `light` branch, at `../triangle` by
  default (`-PtriangleDir=<path>` names another checkout);
- Visual Studio or its Build Tools, with the x64 C++ compiler and a Windows
  SDK (the build finds them with `vswhere`);
- SWIG on the `PATH`.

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
./gradlew test      # 360+ tests: predicates, contract, both meshers, fuzz
```

---

## The facade

The consumer depends only on the `com.example.placeholder.triangle` package:

- **`TriangleMesher`** — the single entry point: `mesh(input) -> output`.
- **`TriangleMesherInput` / `TriangleMesherOutput`** — plain-data DTOs
  (interleaved primitive arrays). They are both the natural Java model and the
  marshalling boundary for the native bindings.
- **`TriangleMeshers`** — factory: `javaMesher()`, `jnaMesher()`,
  `jniMesher()`, `swigMesher()`, `validating(...)`, `differential(...)`,
  `comparing(...)`.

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
      DifferentialTriangleMesher       decorator: run two, compare by contract
      NativeTriangle                   switches + failures, shared by bindings
      NativeLibraryLoader              loads the JNI and SWIG DLLs from the jar
    .java                    pure-Java mesher
      DelaunayTriangulator             phase 1: Bowyer-Watson Delaunay
      ConstrainedDelaunayTriangulator  phase 2: segments, holes, regions
      JavaTriangleMesher               phase 3: + Ruppert refinement (the port)
    .jna                     JNA binding to native Triangle
      JnaTriangleMesher                JNA adapter to triangle.dll
      TriangulateIO, TriangleLibrary   JNA struct + binding
    .jni                     JNI binding to native Triangle
      JniTriangleMesher                JNI adapter to trianglejni.dll
      TriangleJni                      native methods (src/main/c)
    .swig                    SWIG binding to native Triangle
      SwigTriangleMesher               SWIG adapter to triangleswig.dll
      (generated)                      TriangleSwig, TriangulateIo, … (src/main/swig)
```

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
   violation; a canary) and `DifferentialTriangleMesher` (runs a primary and a
   reference, compares **by contract validity, not equality**, and reports
   divergence). These are the migration machinery.

---

## The implementations

### `JavaTriangleMesher` — the pure-Java port

Built and validated phase by phase:

| Phase | Class | Algorithm |
|---|---|---|
| 1 | `DelaunayTriangulator` | Bowyer–Watson incremental insertion |
| 2 | `ConstrainedDelaunayTriangulator` | split crossing segments → Delaunay → recover segments by edge flips → restore constrained Delaunay → flood-fill carve holes/concavities → flood-fill region attributes |
| 3 | `JavaTriangleMesher` | + Ruppert/Üngör refinement (split encroached subsegments with concentric shells; insert off-centre Steiner points for below-bound triangles, deferring to subsegment splits; Miller–Pav–Walkington skip on fine-featured boundaries) |

Because contract equivalence frees the algorithm choice, this uses the simplest
correct algorithms (Bowyer–Watson, Ruppert/Üngör) rather than Triangle's
divide-and-conquer. All geometric tests use the robust `Predicates`.

It honours `minAngleDegrees` and **per-region maximum-area constraints** (the 4th
value of each `regionList` entry). A single *global* area bound (Triangle's `-a`
with no region) is not part of the target API.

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

### `JniTriangleMesher` — JNI adapter

The same call through hand-written JNI glue (`src/main/c/trianglejni.c`): it
hands the input arrays to `triangulate()` and copies Triangle's output straight
into the output DTO's fields. The glue is built with Triangle compiled in, as
`trianglejni.dll`.

### `SwigTriangleMesher` — SWIG adapter

The same call through classes SWIG generates from
`src/main/swig/TriangleSwig.i`: Java fills a `TriangulateIo` struct with C
arrays and calls `triangulate()` much as the JNA adapter does. The interface
adds functions that copy whole arrays across JNI, rather than one element per
call. SWIG's C wrapper is built with Triangle compiled in, as
`triangleswig.dll`.

All three bindings check the input the same way, ask Triangle for the same
mesh with the same switches (`NativeTriangle`), and report failures the same
way, so their outputs are equal field for field; `NativeBindingsTest` checks
that. Gradle builds the JNI and SWIG DLLs from the Triangle checkout and
bundles them in the jar under `win32-x86-64/`, next to `triangle.dll`;
`NativeLibraryLoader` copies each to a directory under `java.io.tmpdir` named by
its hash and loads it from there.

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
`TriangleMesher`, proven by
`DifferentialTest` (every scenario plus a seeded fuzz of random PSLGs — each
mesher must honour the full contract). A safe rollout:

1. Route the consumer through `TriangleMesher` / `TriangleMeshers`.
2. Ship on `jnaMesher()` — works today, battle-tested.
3. Shadow-test with `differential(javaMesher(), jnaMesher())` on real inputs;
   the divergence handler logs (or throws) when the Java mesh is invalid.
4. Switch to `javaMesher()` for a pure-JVM result — no native dependency.

Each step is contract-checked, not byte-compared.

For a stricter diagnostic, use
`TriangleMeshers.comparing(javaMesher(), jnaMesher())`. It validates both
outputs and compares exact point coordinates, triangle connectivity and region
attributes, boundary segments and markers, and adjacency, ignoring node,
triangle, segment and corner ordering. Signed zero coordinates are equivalent.
Different valid refinements or diagonals are reported as differences.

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
| `main/resources/win32-x86-64/triangle.dll` | MSBuild, `build\Release\triangle.dll` | `JnaTriangleMesher` (JNA) |
| `test/resources/contract/predicates.txt` | `predicate_oracle.c` | `PredicatesTest` |
| `test/resources/meshes/*.txt` | `golden_runner.c` (final) and `phase_runner.c` (`.delaunay`, `.cdt`) | `ContractTest`, `PhaseValidationTest` |

The mesh files are validated **structurally** (by `MeshValidator`), not matched
byte-for-byte, since a reimplementation produces a different valid mesh. They
exist to prove `MeshValidator` is a correct oracle at each phase.

The JNI and SWIG DLLs (`trianglejni.dll`, `triangleswig.dll`) are not vendored:
every build compiles them from the Triangle checkout (the `triangleJni` and
`triangleSwig` tasks), with the same compiler settings as Triangle's own build.

`win32-x86-64` is JNA's resource prefix for 64-bit Windows. For other platforms,
build the corresponding shared libraries and place them under the matching
prefix (`linux-x86-64`, `darwin-aarch64`, …); `NativeLibraryLoader` also needs
to learn that prefix.

---

## Tests

`./gradlew test` runs, among others:

- `PredicatesTest` — predicate signs vs the oracle (298).
- `ContractTest` — `MeshValidator` against known-good meshes, plus a teeth-test
  per invariant (a broken mesh must be rejected).
- `PhaseValidationTest` — Delaunay / CDT phase meshes satisfy their phase
  contract.
- `DelaunayTriangulatorTest`, `ConstrainedDelaunayTriangulatorTest`,
  `JavaTriangleMesherTest` — the port, phase by phase, against the contract.
- `NativeBindingsTest` — the JNA, JNI, and SWIG pipelines end to end, and
  their agreement field for field; `JnaTriangleMesherTest`,
  `JniTriangleMesherTest`, and `SwigTriangleMesherTest` check each binding's
  raw failure status.
- `DecoratorsTest`, `DifferentialTest` — the decorators and the
  java-vs-JNA fuzz.

`ScenarioFixtures` holds the shared input scenarios (a port of the C
`scenarios.c`); `MeshDump` parses the vendored reference meshes.

---

## Benchmarks

`./gradlew jmh` runs the JMH benchmarks of the Java mesher and all three native
bindings, and writes the results to `build/jmh.json` as well as the console.
`./gradlew bench` runs a java-vs-JNA micro-benchmark (`light` / `heavy`
synthetic suites, or a directory of captured `.poly` inputs):

```
./gradlew bench --args="heavy"
./gradlew bench --args="src/bench/resources/inputs/regression"
```

The captured corpus (real consumer + fuzz inputs, all at the q=33 bound that drove
the refinement work) is catalogued — by geometry — in
[its README](src/bench/resources/inputs/regression/README.md).

---

## Limitations & possible follow-ups

- **Performance.** Refinement is level with native Triangle; construction and
  the hardest inputs are not. In JMH (Java 8, 2 forks, 2026-12-08), against
  native Triangle through JNA, the refinement kernel takes 0.93–1.34× native's
  time, construction 1.6–2.0×, the captured q=33 hole case 1.7×, the cocircular
  256-gon and the thin annulus 2.7–2.9×, and the integer lattice 6×. On the
  lattice, exact ties send predicates to the `BigDecimal` fallback; porting
  Triangle's adaptive predicates was measured and rejected (§7.3 of
  [docs/refinement-performance.md](docs/refinement-performance.md)). Filtered
  predicates (fast `double` estimate with an exact `BigDecimal` fallback),
  incremental refinement (local Bowyer–Watson insertion), maintained triangle
  adjacency (O(cavity) insertion), a worst-first bad-triangle queue, and a
  maintained encroachment index together took the hard q=33 fine-hole case from
  74 s to ~0.17 s in that work's measurements, with *fewer* triangles than
  native. On size we
  measured java-vs-native counts across the suite and sit at parity or below
  native almost everywhere, so free-vertex deletion (Chew) was evaluated and
  deliberately **not** pursued — high-risk for no measured benefit. The full path,
  steps, lessons, and the size analysis are in
  [docs/refinement-performance.md](docs/refinement-performance.md); the
  small-feature *termination* work behind it (concentric shells + the
  Miller–Pav–Walkington skip) is in
  [docs/refinement-small-features.md](docs/refinement-small-features.md).
- **A global (non-regional) area bound** is not part of the API (per-region max
  area *is* honoured).
- **Native platforms** other than Windows x64 need their shared libraries built:
  JNA's vendored, the JNI and SWIG ones by the build.

---

## Licensing

The pure-Java source here is original work (it implements published algorithms,
validated against Triangle's output). It bundles compiled builds of Jonathan
Shewchuk's **Triangle** (`triangle.dll`, `trianglejni.dll`, and
`triangleswig.dll`) and Triangle-generated data; those
artifacts are covered by Triangle's license — free for non-commercial use with
copyright notices retained. See [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).
