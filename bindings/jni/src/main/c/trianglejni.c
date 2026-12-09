/* JNI glue between TriangleJni.java and Triangle's C API, for JniTriangleMesher.
   It produces the same TriangleMesherOutput as JnaTriangleMesher, field for
   field. */
#include <stddef.h>
/* C Triangle's triangle.h needs REAL, and double is what triangle.c uses.
   VOID void lets trifree take any pointer without a cast. C original's
   declares prototypes only with ANSI_DECLARATORS. */
#define REAL double
#define VOID void
#define ANSI_DECLARATORS
#include "triangle.h"

/* The Rust port's triangle.h gives the status codes other names, with the
   same values. */
#ifndef TRIANGLE_OK
#define TRIANGLE_OK TRI_OK
#endif

/* The status returned when a Java exception is pending, which Java throws
   instead: any but TRIANGLE_OK. C original has only TRIANGLE_ERROR, and the
   others have no such name. */
#define EXCEPTION_PENDING (-1)

#include "com_example_placeholder_triangle_impl_jni_TriangleJni.h"

/* Each setter stores one field of the output object. On failure a Java
   exception is pending (NoSuchFieldError or OutOfMemoryError) and it returns
   0, after which no other JNI call but a release may be made. jint and int are
   both 32 bits wide, so Triangle's int arrays copy as they are. */

static int set_int(JNIEnv *env, jobject obj, jclass cls, const char *name,
                   int value)
{
  jfieldID field = (*env)->GetFieldID(env, cls, name, "I");

  if (field == NULL) {
    return 0;
  }
  (*env)->SetIntField(env, obj, field, (jint) value);
  return 1;
}

static int set_ints(JNIEnv *env, jobject obj, jclass cls, const char *name,
                    const int *values, jsize length)
{
  jfieldID field = (*env)->GetFieldID(env, cls, name, "[I");
  jintArray array;

  if (field == NULL) {
    return 0;
  }
  array = (*env)->NewIntArray(env, length);
  if (array == NULL) {
    return 0;
  }
  if (length > 0) {
    (*env)->SetIntArrayRegion(env, array, 0, length, (const jint *) values);
  }
  (*env)->SetObjectField(env, obj, field, array);
  (*env)->DeleteLocalRef(env, array);
  return 1;
}

static int set_doubles(JNIEnv *env, jobject obj, jclass cls, const char *name,
                       const double *values, jsize length)
{
  jfieldID field = (*env)->GetFieldID(env, cls, name, "[D");
  jdoubleArray array;

  if (field == NULL) {
    return 0;
  }
  array = (*env)->NewDoubleArray(env, length);
  if (array == NULL) {
    return 0;
  }
  if (length > 0) {
    (*env)->SetDoubleArrayRegion(env, array, 0, length, values);
  }
  (*env)->SetObjectField(env, obj, field, array);
  (*env)->DeleteLocalRef(env, array);
  return 1;
}

/* Store only each triangle's first attribute, its region attribute. */
static int set_first_attributes(JNIEnv *env, jobject obj, jclass cls,
                                const struct triangulateio *out)
{
  jfieldID field = (*env)->GetFieldID(env, cls, "triangleAttributeList", "[D");
  jdoubleArray array;
  jdouble *first;
  int i;

  if (field == NULL) {
    return 0;
  }
  array = (*env)->NewDoubleArray(env, out->numberoftriangles);
  if (array == NULL) {
    return 0;
  }
  first = (*env)->GetPrimitiveArrayCritical(env, array, NULL);
  if (first == NULL) {
    return 0;
  }
  for (i = 0; i < out->numberoftriangles; i++) {
    first[i] = out->triangleattributelist[i * out->numberoftriangleattributes];
  }
  (*env)->ReleasePrimitiveArrayCritical(env, array, first, 0);
  (*env)->SetObjectField(env, obj, field, array);
  (*env)->DeleteLocalRef(env, array);
  return 1;
}

/* Copy Triangle's output into the TriangleMesherOutput, as JnaTriangleMesher
   reads it. Returns 0 with an exception pending if a copy failed. */
static int fill_output(JNIEnv *env, jobject output,
                       const struct triangulateio *out)
{
  jclass cls = (*env)->GetObjectClass(env, output);
  int corners = out->numberofcorners > 0 ? out->numberofcorners : 3;

  return set_int(env, output, cls, "numberOfPoints", out->numberofpoints)
      && set_int(env, output, cls, "numberOfTriangles", out->numberoftriangles)
      && set_int(env, output, cls, "numberOfSegments", out->numberofsegments)
      && set_doubles(env, output, cls, "pointList", out->pointlist,
                     out->pointlist != NULL ? out->numberofpoints * 2 : 0)
      && set_ints(env, output, cls, "triangleList", out->trianglelist,
                  out->trianglelist != NULL
                      ? out->numberoftriangles * corners : 0)
      && (out->numberoftriangleattributes <= 0
          || out->triangleattributelist == NULL
          || set_first_attributes(env, output, cls, out))
      && (out->neighborlist == NULL
          || set_ints(env, output, cls, "neighborList", out->neighborlist,
                      out->numberoftriangles * 3))
      && (out->segmentlist == NULL
          || set_ints(env, output, cls, "segmentList", out->segmentlist,
                      out->numberofsegments * 2))
      && (out->segmentmarkerlist == NULL
          || set_ints(env, output, cls, "segmentMarkerList",
                      out->segmentmarkerlist, out->numberofsegments));
}

/* Free only the arrays Triangle allocated: holelist and regionlist point at
   the input's. */
static void free_output(struct triangulateio *out)
{
  trifree(out->pointlist);
  trifree(out->pointattributelist);
  trifree(out->pointmarkerlist);
  trifree(out->trianglelist);
  trifree(out->triangleattributelist);
  trifree(out->neighborlist);
  trifree(out->segmentlist);
  trifree(out->segmentmarkerlist);
  trifree(out->edgelist);
  trifree(out->edgemarkerlist);
}

JNIEXPORT jint JNICALL
Java_com_example_placeholder_triangle_impl_jni_TriangleJni_triangulate(
    JNIEnv *env, jclass cls, jstring switches,
    jdoubleArray points, jint numberOfPoints,
    jintArray segments, jintArray segmentMarkers, jint numberOfSegments,
    jdoubleArray holes, jint numberOfHoles,
    jdoubleArray regions, jint numberOfRegions,
    jobject output)
{
  /* Null output pointers tell Triangle to allocate the arrays itself. */
  struct triangulateio in = {0}, out = {0};
  const char *sw;
  jint status = EXCEPTION_PENDING;

  /* Each Get may fail with an OutOfMemoryError pending, after which only
     releases are allowed, so stop at the first failure. Triangle reads the
     arrays and never writes them. */
  sw = (*env)->GetStringUTFChars(env, switches, NULL);
  if (sw == NULL) {
    return status;
  }
  in.pointlist = (*env)->GetDoubleArrayElements(env, points, NULL);
  if (in.pointlist == NULL) {
    goto release;
  }
  in.numberofpoints = numberOfPoints;
  if (segments != NULL) {
    in.segmentlist = (int *) (*env)->GetIntArrayElements(env, segments, NULL);
    if (in.segmentlist == NULL) {
      goto release;
    }
    in.numberofsegments = numberOfSegments;
  }
  if (segmentMarkers != NULL) {
    in.segmentmarkerlist =
        (int *) (*env)->GetIntArrayElements(env, segmentMarkers, NULL);
    if (in.segmentmarkerlist == NULL) {
      goto release;
    }
  }
  if (holes != NULL) {
    in.holelist = (*env)->GetDoubleArrayElements(env, holes, NULL);
    if (in.holelist == NULL) {
      goto release;
    }
    in.numberofholes = numberOfHoles;
  }
  if (regions != NULL) {
    in.regionlist = (*env)->GetDoubleArrayElements(env, regions, NULL);
    if (in.regionlist == NULL) {
      goto release;
    }
    in.numberofregions = numberOfRegions;
  }

  /* Triangle only reads the switches. */
  status = triangulate((char *) sw, &in, &out, NULL);
  if (status == TRIANGLE_OK) {
    fill_output(env, output, &out);
    free_output(&out);
  }
  /* On failure C light and Rust have freed what they allocated and left out
     as it was. C original leaks it, which a test run can live with. */

release:
  /* JNI_ABORT: nothing changed, so copy nothing back. */
  if (in.regionlist != NULL) {
    (*env)->ReleaseDoubleArrayElements(env, regions, in.regionlist, JNI_ABORT);
  }
  if (in.holelist != NULL) {
    (*env)->ReleaseDoubleArrayElements(env, holes, in.holelist, JNI_ABORT);
  }
  if (in.segmentmarkerlist != NULL) {
    (*env)->ReleaseIntArrayElements(env, segmentMarkers,
                                    (jint *) in.segmentmarkerlist, JNI_ABORT);
  }
  if (in.segmentlist != NULL) {
    (*env)->ReleaseIntArrayElements(env, segments, (jint *) in.segmentlist,
                                    JNI_ABORT);
  }
  if (in.pointlist != NULL) {
    (*env)->ReleaseDoubleArrayElements(env, points, in.pointlist, JNI_ABORT);
  }
  (*env)->ReleaseStringUTFChars(env, switches, sw);
  return status;
}

JNIEXPORT jstring JNICALL
Java_com_example_placeholder_triangle_impl_jni_TriangleJni_tristrerror(
    JNIEnv *env, jclass cls, jint status)
{
  return (*env)->NewStringUTF(env, tristrerror((int) status));
}
