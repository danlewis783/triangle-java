/**
 * The pure-Java mesher on Java 25: Jonathan Richard Shewchuk's Triangle 1.6, reduced to a library, translated into Java
 * from a Rust port of it, so that for the same input and switches it produces the mesh the C library produces.
 * <p>
 * It is the Java 8 port, {@code com.example.placeholder.triangle.impl.java}, rewritten in the language's newer
 * features: records for the input, the output, the switches, and the values the algorithms pass around; sealed
 * hierarchies; switch expressions and patterns. The algorithms, the order of every floating-point operation, and the
 * order in which mesh items are allocated and visited are the Java 8 port's, so the two give the same mesh.
 * <p>
 * This package is a modified version of Triangle. It remains under the copyright of Triangle's author, Copyright 1993,
 * 1995, 1997, 1998, 2002, 2005 Jonathan Richard Shewchuk, and may be used and distributed only under Triangle's terms:
 * private, research, and institutional use is free, source and object code of a modified version must be made freely
 * available without charge, and distribution as part of a commercial system is permissible only by direct arrangement
 * with the author. TRIANGLE_LICENSE.txt, at the root of the repository and in the jar's META-INF, gives the notice of
 * modifications and the header of triangle.c, with the terms in full.
 * <p>
 * {@link com.example.placeholder.triangle.impl.java25.Triangle} is the entry point, and
 * {@link com.example.placeholder.triangle.impl.java25.Java25TriangleMesher} adapts it to
 * {@link com.example.placeholder.triangle.TriangleMesher}.
 */
@NotNullByDefault
package com.example.placeholder.triangle.impl.java25;

import org.jetbrains.annotations.NotNullByDefault;