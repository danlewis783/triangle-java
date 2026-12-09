/* SWIG interface that wraps Triangle's C API in Java classes, for
   SwigTriangleMesher. */
%module TriangleSwig

/* triangle.h needs REAL, and double is what triangle.c uses. VOID void lets
   trifree take any pointer without a cast. C original's triangle.h declares
   prototypes only with ANSI_DECLARATORS. This block gives them to the C
   wrapper that SWIG generates, which is compiled with each backend's
   triangle.h. */
%{
#include <stdlib.h>
#include <string.h>
#define REAL double
#define VOID void
#define ANSI_DECLARATORS
#include "triangle.h"
%}

/* SWIG's own preprocessor needs the same definitions to read triangle.h. */
#define REAL double
#define VOID void

/* The generated classes are internals of SwigTriangleMesher, so keep them
   package-private: the module class, its JNI class and constants, the
   struct's proxy class, and the pointer classes. */
%pragma(java) moduleclassmodifiers="final class"
%pragma(java) jniclassclassmodifiers="final class"
%pragma(java) constantsmodifiers="interface"
%typemap(javaclassmodifiers) SWIGTYPE, SWIGTYPE *, SWIGTYPE &, SWIGTYPE [] "final class"

/* Load the wrapper DLL when Java first uses the generated classes: the one
   the system property triangle.swig.library names, or else the one bundled
   on the classpath. */
%pragma(java) jniclassimports="import com.example.placeholder.triangle.impl.NativeLibraryLoader;"
%pragma(java) jniclasscode=%{
  static {
    NativeLibraryLoader.load("triangleswig", "triangle.swig.library");
  }
%}

/* The TRIANGLE_ status codes as Java constants, not calls into the DLL. */
%javaconst(1);

/* Java sees double * and int * as opaque pointers. These functions copy
   whole arrays between Java and C, so a mesh crosses JNI in a few calls
   instead of one call per element. arrays_java.i maps each parameter named
   java_values or java_target to a Java array: SWIG copies the Java array into
   a temporary C array for the call, then copies it back. */
%include "arrays_java.i"
%apply double[] { double *java_values, double *java_target };
%apply int[] { int *java_values, int *java_target };

/* Java cannot convert those pointers to the void * that trifree takes, so
   wrap trifree once for each array type instead. */
%ignore trifree;

%inline %{
/* A new C array holding the first count values of java_values, for Triangle
   to read; free it with free_doubles. Null if out of memory. */
double *new_doubles(double *java_values, int count)
{
  double *values = (double *) malloc((count > 0 ? count : 1) * sizeof(double));
  if (values != NULL && count > 0) {
    memcpy(values, java_values, count * sizeof(double));
  }
  return values;
}

int *new_ints(int *java_values, int count)
{
  int *values = (int *) malloc((count > 0 ? count : 1) * sizeof(int));
  if (values != NULL && count > 0) {
    memcpy(values, java_values, count * sizeof(int));
  }
  return values;
}

void free_doubles(double *values) { free(values); }
void free_ints(int *values) { free(values); }

/* Copy the first count values of a C array into java_target, a Java array of
   at least that length. */
void get_doubles(const double *values, int count, double *java_target)
{
  memcpy(java_target, values, count * sizeof(double));
}

void get_ints(const int *values, int count, int *java_target)
{
  memcpy(java_target, values, count * sizeof(int));
}

void trifree_doubles(double *values) { trifree(values); }
void trifree_ints(int *values) { trifree(values); }
%}

/* Wrap struct triangulateio, triangulate, tristrerror, and the TRIANGLE_
   status codes as triangle.h declares them; the struct's Java class takes a
   Java-style name. */
%rename(TriangulateIo) triangulateio;
%include "triangle.h"
