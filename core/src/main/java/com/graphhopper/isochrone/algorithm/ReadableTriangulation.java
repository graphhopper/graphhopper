/*
 *  Licensed to GraphHopper GmbH under one or more contributor
 *  license agreements. See the NOTICE file distributed with this work for
 *  additional information regarding copyright ownership.
 *
 *  GraphHopper GmbH licenses this file to you under the Apache License,
 *  Version 2.0 (the "License"); you may not use this file except in
 *  compliance with the License. You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package com.graphhopper.isochrone.algorithm;

import org.locationtech.jts.triangulate.quadedge.QuadEdgeSubdivision;

import java.util.Collection;

public interface ReadableTriangulation {

    Collection<ReadableQuadEdge> getEdges();

    static ReadableTriangulation wrap(Triangulation triangulation) {
        return new TriangulationAsReadableTriangulation(triangulation);
    }

    static ReadableTriangulation wrap(QuadEdgeSubdivision quadEdgeSubdivision) {
        return new QuadEdgeSubdivisionAsReadableTriangulation(quadEdgeSubdivision);
    }

    ReadableQuadEdge getEdge(int v1, int v2);

    public ReadableQuadEdge getVertexQuadEdge(int v);

    /**
     * How far from a vertex that was reached the contour runs towards a neighbor that was not, in meters, though
     * never beyond the middle between them.
     * <p>
     * 0 is for a triangulation of only the vertices that were reached, where those that were not are the corners
     * of a distant frame: there the contour runs a millionth of the way. In a triangulation of a whole road network
     * the next vertex that was not reached can be a few meters down the road, and a millionth of that is less than
     * the coordinates of a response can tell apart: a road that leads into an area that was not reached would be a
     * strip without width. Such a triangulation gives the width of half a road here.
     */
    default double getContourDistanceToUnreachedMeters() {
        return 0;
    }
}
