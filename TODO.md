# TODO: the test matrix

The goal is to test every combination marked `Y`:

|             | C Original | C Light | Rust | Java 8 | Java 25 |
| ----------- | ---------- | ------- | ---- | ------ | ------- |
| Java 8 JNI  | Y          | Y       | Y    |        |         |
| Java 8 JNA  | Y          | Y       | Y    |        |         |
| Java 8 SWIG | Y          | Y       | Y    |        |         |
| Java 25 FFM | Y          | Y       | Y    |        |         |
| Java 8      |            |         |      | Y      |         |
| Java 25     |            |         |      |        | Y       |

The repositories live side by side in `C:\tools\projects\triangle`:
`triangle-jvm` (this one), `triangle-c` and `triangle-rust`. The C and Rust
code stays in its own repository; this one uses only what they build.

Each step ends in something that can be run.

## 1. Split triangle-jvm into subprojects, changing no behaviour (done)

- `api`: the mesher interface, input and output types, and contract tests
  (Java 8).
- `ports/java8`: today's pure-Java port.
- `bindings/jni`, `bindings/jna`, `bindings/swig`: today's bindings.
- `fixtures`: inputs and golden meshes, shared.
- `matrix`: the exact-match and differential tests, and the JMH benchmarks.

Done when the same 788 tests pass. Only `api`, the ports and the bindings
are published, so a consumer still sees a Java 8 library.

## 2. Add a `natives` subproject that builds the three libraries (done)

- Each library exports `triangulate` and `trifree` through `triangle.h`'s
  C interface. Rust already builds a `cdylib` and a `staticlib`.
  triangle-c already has `msvc\triangle.vcxproj` and
  `msvc\triangle-static.vcxproj`.
- Build them first from the sibling checkouts (`..\triangle-c`,
  `..\triangle-rust`), as the JNI and SWIG glue does today.
- Later, pin versions: for example, publish each library as a zip (DLL,
  static library and `triangle.h`) to `C:\tools\mvn-local-repo` and
  resolve it by version.

## 3. Pass the library to each binding as a parameter (done)

- JNA, and FFM later, load `triangle-<backend>.dll` by path.
- JNI and SWIG glue is built once per library and linked to its static
  library: `trianglejni-<backend>.dll` and `triangleswig-<backend>.dll`.
- JNI and SWIG can't run two libraries in one JVM: the glue binds
  `native` methods to one Java class, and the JVM uses whichever DLL
  loaded first. So each (binding, library) pair gets its own Gradle
  `Test` task, in its own JVM.

Done when the Java 8 rows run with C light and Rust.

## 4. Make a bug-fixes-only branch of C original in triangle-c (done)

- Base it on `main`: Triangle 1.6 nearly untouched (two MODIFICATION
  marks), with `main()` and 45 `exit` calls still in it.
- No exit: `triexit` long-jumps back into `triangulate`, which returns an
  error status. This is the smallest change. It leaks memory on errors,
  which a test run can live with.
- Probably the crash fixes too: all vertices at one location, collinear
  vertices with `c`, `q` or `a` but without `p`, and a segment that ends
  at a duplicate vertex. The alternative is for the matrix to skip those
  inputs, as Rust's differential tests do.
- Not the input checks, thread safety, the edge-order fix or the
  speed-ups.
- The library build: `TRILIBRARY`, with `triangulate` and `trifree`
  exported.

Then C original fills its column. Its tests run one at a time, because it
keeps global state. Its edge list (`-e`) depends on where `malloc` puts
memory, so the matrix compares its edges as a set, or not at all.

## 5. Add the FFM binding on Java 25 (done)

- Its own subproject on a Java 25 toolchain.
- Generated with `jextract` from `triangle.h`, or written by hand.
- Loads each library by path, as JNA does.

Written by hand, in `bindings/ffm`. Its cells, `ffmCOriginalTest`,
`ffmCLightTest` and `ffmRustTest`, run `BindingCellTest` on Java 25.

## 6. Write the Java 25 port (done)

- A rewrite of the Java 8 port in `ports/java25` that uses the new
  language features.
- The matrix checks that it is exact from its first test.
- The Java 25 caller lives beside it, in `matrix` or in its own
  subproject.

In `ports/java25`, package `impl.java25`, as `triangle-java25`; the
Java 25 caller is `matrix`'s `java25Test` suite: `Java25ExactMatchTest`
and `Java25TriangleMesherTest`.

## The matrix

Every cell is compared with the same expected mesh per case. The known
exceptions for C original are stated explicitly:

- edge order (`-e`);
- the status it returns for bad input.
