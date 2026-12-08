# Native Triangle library (Windows x86-64)

`triangle.dll` is the reduced, library-only build of Jonathan Shewchuk's
Triangle 1.6 from the `light` branch of the triangle repository. JNA loads it
from this classpath location (`/win32-x86-64/triangle.dll`) for
`NativeTriangleMesher`.

## Provenance

- repo: `triangle`, branch `light`. Its `README` lists what was removed and
  changed; each change is marked MODIFICATION in `triangle.c`.
- build: MSBuild with the MSVC toolchain, as `README-WINDOWS.md` in that repo
  describes. From the repository root, in a Developer PowerShell:

  ```powershell
  msbuild test\test.proj -p:Configuration=Release
  ```

  which builds the library, runs its tests, and leaves the DLL at
  `build\Release\triangle.dll`. It links the Microsoft runtime statically, so
  it needs no Visual C++ redistributable.
- exports: `triangulate` (returns a status code), `trifree`, `tristrerror`

Rebuild and re-copy if `triangle.c` changes. For other platforms, build the
corresponding shared library (`.so` / `.dylib`) and place it under the matching
JNA resource prefix (e.g. `linux-x86-64`, `darwin-aarch64`).
