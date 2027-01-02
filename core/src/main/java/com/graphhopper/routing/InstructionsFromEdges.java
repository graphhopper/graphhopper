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
package com.graphhopper.routing;

import com.graphhopper.routing.ev.*;
import com.graphhopper.routing.util.DirectedEdgeFilter;
import com.graphhopper.routing.util.TransportationMode;
import com.graphhopper.routing.weighting.Weighting;
import com.graphhopper.storage.Graph;
import com.graphhopper.storage.NodeAccess;
import com.graphhopper.util.*;
import com.graphhopper.util.shapes.GHPoint;

import java.util.List;

import static com.graphhopper.util.Instruction.ROUNDABOUT_EXIT;
import static com.graphhopper.util.Parameters.Details.*;

/**
 * This class calculates instructions from the edges in a Path.
 *
 * @author Peter Karich
 * @author Robin Boldt
 * @author jan soe
 */
public class InstructionsFromEdges implements Path.EdgeVisitor {

    private final Weighting weighting;
    // This includes edges where car or base access is true, or where the weighting is finite, see #3223. (for 'base' see Profile.getInstructionsBaseMode)
    private final DirectedEdgeFilter candidateEdges;
    private final NodeAccess nodeAccess;

    private final InstructionList ways;
    private final boolean includeRoundaboutExits;
    private final EdgeExplorer outEdgeExplorer;
    private final EdgeExplorer allExplorer;
    private final BooleanEncodedValue roundaboutEnc;
    private final BooleanEncodedValue roadClassLinkEnc;
    private final EnumEncodedValue<RoadClass> roadClassEnc;
    private final EnumEncodedValue<RoadEnvironment> roadEnvEnc;
    private final IntEncodedValue lanesEnc;
    private final DecimalEncodedValue maxSpeedEnc;

    /**
     * True when the current instruction started on an unnamed link road and we want to
     * replace its blank name later with the first suitable named non-link major road
     * encountered on the actual routed continuation of the same instruction.
     */
    private boolean prevInstructionNeedsNameFallback;

    /*
     * We need three points to make directions
     *
     *        (1)----(2)
     *        /
     *       /
     *    (0)
     *
     * 0 is the node visited at t-2, 1 is the node visited
     * at t-1 and 2 is the node being visited at instant t.
     * orientation is the angle of the vector(1->2) expressed
     * as atan2, while previousOrientation is the angle of the
     * vector(0->1)
     * Intuitively, if orientation is smaller than
     * previousOrientation, then we have to turn right, while
     * if it is greater we have to turn left. To make this
     * algorithm work, we need to make the comparison by
     * considering orientation belonging to the interval
     * [ - pi + previousOrientation , + pi + previousOrientation ]
     */
    private EdgeIteratorState prevEdge;
    private double prevLat;
    private double prevLon;
    private double doublePrevLat, doublePrevLon; // Lat and Lon of node t-2
    private int prevNode;
    private double prevOrientation;
    private double prevInstructionPrevOrientation = Double.NaN;
    private Instruction prevInstruction;
    private boolean prevInRoundabout;
    /*
     * Signed heading change along the roundabout itself (pillar points and the turns between
     * consecutive roundabout edges). Positive is a leftward sweep. This is deliberately not
     * prevOrientation: that value stays the entrance heading used for deltaInOut.
     * The approach and departure segments are never added.
     */
    private double roundaboutRotation;
    private double roundaboutHeading;
    private boolean roundaboutHeadingSet;
    private double roundaboutPrevLat, roundaboutPrevLon;
    private boolean roundaboutHasPoint;
    // Entrance turn, used only when the traversed geometry has no usable curvature. NaN if the route starts on the roundabout.
    private double roundaboutEntranceDelta = Double.NaN;
    private String prevDestinationAndRef;
    private String prevName;
    private RoadEnvironment prevRoadEnv;
    private String prevInstructionName;

    private static final int MAX_U_TURN_DISTANCE = 35;
    // Below this the traversed roundabout section is nearly straight and its curvature is only noise.
    private static final double MIN_ROUNDABOUT_ROTATION = Math.toRadians(5);

    public InstructionsFromEdges(Graph graph, Weighting weighting, EncodedValueLookup evLookup,
                                 InstructionList ways, boolean includeRoundaboutExits) {
        this(graph, weighting, TransportationMode.CAR, evLookup, ways, includeRoundaboutExits);
    }

    public InstructionsFromEdges(Graph graph, Weighting weighting, TransportationMode instructionsBaseMode, EncodedValueLookup evLookup,
                                 InstructionList ways, boolean includeRoundaboutExits) {
        this.weighting = weighting;
        this.roundaboutEnc = evLookup.getBooleanEncodedValue(Roundabout.KEY);
        this.roadEnvEnc = evLookup.getEnumEncodedValue(RoadEnvironment.KEY, RoadEnvironment.class);
        this.roadClassEnc = evLookup.getEnumEncodedValue(RoadClass.KEY, RoadClass.class);
        this.roadClassLinkEnc = evLookup.getBooleanEncodedValue(RoadClassLink.KEY);
        this.maxSpeedEnc = evLookup.getDecimalEncodedValue(MaxSpeed.KEY);
        this.lanesEnc = evLookup.hasEncodedValue(Lanes.KEY) ? evLookup.getIntEncodedValue(Lanes.KEY) : null;
        this.nodeAccess = graph.getNodeAccess();
        this.ways = ways;
        this.includeRoundaboutExits = includeRoundaboutExits;
        prevNode = -1;
        prevInRoundabout = false;
        prevName = null;
        prevRoadEnv = null;
        prevInstructionNeedsNameFallback = false;

        // the driver perceives an edge as accessible if it belongs to the general (car) road network or to the
        // infrastructure of the instructions_base_mode vehicle, even if it is blocked for the current request (#3223)
        BooleanEncodedValue carAccessEnc = evLookup.getBooleanEncodedValue(VehicleAccess.key("car"));
        String accessKey = VehicleAccess.key(Helper.toLowerCase(instructionsBaseMode.name()));
        BooleanEncodedValue baseAccessEnc = evLookup.hasEncodedValue(accessKey) ? evLookup.getBooleanEncodedValue(accessKey) : carAccessEnc;
        DirectedEdgeFilter carOrBaseAccess = (edge, reverse) -> reverse
                ? edge.getReverse(carAccessEnc) || edge.getReverse(baseAccessEnc)
                : edge.get(carAccessEnc) || edge.get(baseAccessEnc);
        // and an edge without such access (e.g. a path for the car mode) is still a candidate if the current request can use it
        candidateEdges = (edge, reverse) -> carOrBaseAccess.accept(edge, reverse)
                || Double.isFinite(weighting.calcEdgeWeight(edge, reverse));
        // roundabout exits are counted the same way, but roads leading in are not counted, even if the
        // current request could use them, see #3079
        outEdgeExplorer = graph.createEdgeExplorer(edge -> carOrBaseAccess.accept(edge, false)
                || !carOrBaseAccess.accept(edge, true) && Double.isFinite(weighting.calcEdgeWeight(edge, false)));
        allExplorer = graph.createEdgeExplorer();
    }

    static InstructionList calcInstructions(Path path, Graph graph, Weighting weighting,
                                            EncodedValueLookup evLookup, final Translation tr) {
        return calcInstructions(path, graph, weighting, evLookup, tr, false);
    }

    static InstructionList calcInstructions(Path path, Graph graph, Weighting weighting,
                                            EncodedValueLookup evLookup, final Translation tr,
                                            boolean includeRoundaboutExits) {
        return calcInstructions(path, graph, weighting, TransportationMode.CAR, evLookup, tr, includeRoundaboutExits);
    }

    static InstructionList calcInstructions(Path path, Graph graph, Weighting weighting, TransportationMode instructionsBaseMode,
                                            EncodedValueLookup evLookup, final Translation tr,
                                            boolean includeRoundaboutExits) {
        return calcInstructions(List.of(path), graph, weighting, instructionsBaseMode, evLookup, tr, includeRoundaboutExits);
    }

    /**
     * Calculates the instructions for consecutive paths as if they were one path.
     */
    public static InstructionList calcInstructions(List<Path> paths, Graph graph, Weighting weighting, TransportationMode instructionsBaseMode,
                                                   EncodedValueLookup evLookup, final Translation tr,
                                                   boolean includeRoundaboutExits) {
        final InstructionList ways = new InstructionList(tr);
        if (paths.stream().anyMatch(p -> !p.isFound()))
            return ways;
        // finish() needs at least one edge
        if (paths.stream().allMatch(p -> p.getEdgeCount() == 0)) {
            ways.add(new FinishInstruction(graph.getNodeAccess(), paths.get(paths.size() - 1).getEndNode()));
            return ways;
        }
        InstructionsFromEdges visitor = new InstructionsFromEdges(graph, weighting, instructionsBaseMode, evLookup, ways, includeRoundaboutExits);
        // finish only once after the last path
        for (Path path : paths)
            path.forEveryEdge(visitor::next);
        visitor.finish();
        return ways;
    }

    @Override
    public void next(EdgeIteratorState edge, int index, int prevEdgeId) {
        // baseNode is the current node and adjNode is the next
        int adjNode = edge.getAdjNode();
        int baseNode = edge.getBaseNode();

        if (prevNode == -1) {
            prevLat = this.nodeAccess.getLat(baseNode);
            prevLon = this.nodeAccess.getLon(baseNode);
        }

        double adjLat = nodeAccess.getLat(adjNode);
        double adjLon = nodeAccess.getLon(adjNode);
        double latitude, longitude;

        PointList wayGeo = edge.fetchWayGeometry(FetchMode.ALL);
        boolean isRoundabout = edge.get(roundaboutEnc);

        if (wayGeo.size() <= 2) {
            latitude = adjLat;
            longitude = adjLon;
        } else {
            latitude = wayGeo.getLat(1);
            longitude = wayGeo.getLon(1);
            assert Double.compare(prevLat, nodeAccess.getLat(baseNode)) == 0;
            assert Double.compare(prevLon, nodeAccess.getLon(baseNode)) == 0;
        }

        final String name = (String) edge.getValue(STREET_NAME);
        final String ref = (String) edge.getValue(STREET_REF);
        final String destination = (String) edge.getValue(STREET_DESTINATION); // getValue is fast if it does not exist in edge
        final String destinationRef = (String) edge.getValue(STREET_DESTINATION_REF);
        final String motorwayJunction = (String) edge.getValue(MOTORWAY_JUNCTION);
        final RoadEnvironment roadEnv = edge.get(roadEnvEnc);

        if ((prevInstruction == null) && (!isRoundabout)) // very first instruction (if not in Roundabout)
        {
            int sign = Instruction.CONTINUE_ON_STREET;
            prevInstruction = new Instruction(sign, name, new PointList(10, nodeAccess.is3D()));
            prevInstruction.setExtraInfo(STREET_REF, ref);
            prevInstruction.setExtraInfo(STREET_DESTINATION, destination);
            prevInstruction.setExtraInfo(STREET_DESTINATION_REF, destinationRef);
            prevInstruction.setExtraInfo(MOTORWAY_JUNCTION, motorwayJunction);
            prevInstruction.setExtraInfo("ferry", InstructionsHelper.createFerryInfo(roadEnv, prevRoadEnv));

            double startLat = nodeAccess.getLat(baseNode);
            double startLon = nodeAccess.getLon(baseNode);
            double heading = AngleCalc.ANGLE_CALC.calcAzimuth(startLat, startLon, latitude, longitude);
            prevInstruction.setExtraInfo("heading", Helper.round(heading, 2));
            ways.add(prevInstruction);

            // If the route starts on an unnamed link road, keep a deferred fallback pending.
            prevInstructionNeedsNameFallback = isBlank(name) && isLinkRoad(edge);

            prevName = name;
            prevRoadEnv = roadEnv;
            prevDestinationAndRef = destination + destinationRef;

        } else if (isRoundabout) {
            // remark: names and annotations within roundabout are ignored
            if (!prevInRoundabout) //just entered roundabout
            {
                resetRoundaboutRotation();
                RoundaboutInstruction roundaboutInstruction = new RoundaboutInstruction(Instruction.ROUNDABOUT_USE, name,
                        new PointList(10, nodeAccess.is3D()));
                prevInstructionPrevOrientation = prevOrientation;
                if (prevInstruction != null) {
                    // check if there is an exit at the same node the roundabout was entered
                    EdgeIterator edgeIter = outEdgeExplorer.setBaseNode(baseNode);
                    while (edgeIter.next()) {
                        if ((edgeIter.getAdjNode() != prevNode) && !edgeIter.get(roundaboutEnc)) {
                            roundaboutInstruction.increaseExitNumber();
                            break;
                        }
                    }

                    // previous orientation is last orientation before entering roundabout
                    prevOrientation = AngleCalc.ANGLE_CALC.calcOrientation(doublePrevLat, doublePrevLon, prevLat, prevLon);

                    // Entrance turn is kept as fallback evidence. Right turn == counterclockwise.
                    // The instruction direction is deferred until the roundabout geometry is known.
                    double orientation = AngleCalc.ANGLE_CALC.calcOrientation(prevLat, prevLon, latitude, longitude);
                    orientation = AngleCalc.ANGLE_CALC.alignOrientation(prevOrientation, orientation);
                    roundaboutEntranceDelta = orientation - prevOrientation;

                } else // first instructions is roundabout instruction
                {
                    prevOrientation = AngleCalc.ANGLE_CALC.calcOrientation(prevLat, prevLon, latitude, longitude);
                    prevName = name;
                    prevRoadEnv = roadEnv;
                    prevDestinationAndRef = destination + destinationRef;
                }
                prevInstruction = roundaboutInstruction;
                ways.add(prevInstruction);
            }

            accumulateRoundaboutRotation(wayGeo);

            // once in roundabout, deferred fallback should not leak into roundabout instructions
            prevInstructionNeedsNameFallback = false;

            // Add passed exits to instruction. A node is counted if there is at least one outgoing edge
            // out of the roundabout
            EdgeIterator edgeIter = outEdgeExplorer.setBaseNode(edge.getAdjNode());
            while (edgeIter.next()) {
                if (!edgeIter.get(roundaboutEnc)) {
                    ((RoundaboutInstruction) prevInstruction).increaseExitNumber();
                    break;
                }
            }

        } else if (prevInRoundabout) // exit roundabout
        {
            prevInstruction.setName(name == null ? "" : name);
            prevInstruction.setExtraInfo(STREET_REF, ref);
            prevInstruction.setExtraInfo(STREET_DESTINATION, destination);
            prevInstruction.setExtraInfo(STREET_DESTINATION_REF, destinationRef);
            prevInstruction.setExtraInfo(MOTORWAY_JUNCTION, motorwayJunction);
            prevInstruction.setExtraInfo("ferry", InstructionsHelper.createFerryInfo(roadEnv, prevRoadEnv));

            // calc angle between roundabout entrance and exit
            double orientation = AngleCalc.ANGLE_CALC.calcOrientation(prevLat, prevLon, latitude, longitude);
            orientation = AngleCalc.ANGLE_CALC.alignOrientation(prevOrientation, orientation);
            double deltaInOut = (orientation - prevOrientation);

            // Exit turn is fallback evidence when the roundabout geometry has no usable curvature.
            // Right turn == counterclockwise and vice versa.
            double recentOrientation = AngleCalc.ANGLE_CALC.calcOrientation(doublePrevLat, doublePrevLon, prevLat, prevLon);
            orientation = AngleCalc.ANGLE_CALC.alignOrientation(recentOrientation, orientation);
            double deltaOut = (orientation - recentOrientation);

            RoundaboutInstruction rInstr = (RoundaboutInstruction) prevInstruction;
            rInstr.setRadian(deltaInOut);
            applyRoundaboutDirection(rInstr, deltaOut);

            // we use an exit that is not considered as it has no car or base access (#3081)
            if (rInstr.getExitNumber() == 0) rInstr.increaseExitNumber();

            if (includeRoundaboutExits) {
                // do not set radian and dir of rotation as exit should not have to know turn_angle or dirOfRotation.
                // the exit number is carried over so that navigation clients can show it while inside the roundabout
                prevInstruction = new RoundaboutInstruction(ROUNDABOUT_EXIT, name, new PointList(10, nodeAccess.is3D())).
                        setExitNumber(rInstr.getExitNumber());
                ways.add(prevInstruction);
            }

            ((RoundaboutInstruction) prevInstruction).setExited();
            prevInstructionPrevOrientation = prevOrientation;
            prevOrientation = orientation;

            // exiting roundabout: no deferred fallback from previous instruction
            prevInstructionNeedsNameFallback = false;

            prevInstructionName = prevName;
            prevName = name;
            prevRoadEnv = roadEnv;
            prevDestinationAndRef = destination + destinationRef;

        } else {
            int sign = getTurn(edge, baseNode, prevNode, adjNode, name, destination + destinationRef);

            if (prevInstructionNeedsNameFallback
                    && sign == Instruction.IGNORE
                    && isMajorNonLinkRoad(edge)
                    && hasUsableRoadLabel(name, ref)
                    && !hasDestinationInfo(prevInstruction)) {

                prevInstruction.setName(name);
                prevInstruction.setExtraInfo(STREET_REF, ref);
                prevInstructionNeedsNameFallback = false;
            }

            if (sign != Instruction.IGNORE) {
                /*
                    Check if the next instruction is likely to only be a short connector to execute a u-turn
                    --A->--
                           |    <-- This is the short connector
                    --B-<--
                    Road A and Road B have to have the same name and roughly the same, but opposite orientation, otherwise we are assuming this is no u-turn.

                    Note: This approach only works if there a turn instruction for A->Connector and Connector->B.
                    Currently we don't create a turn instruction if there is no other possible turn
                    We only create a u-turn if edge B is a one-way, see #1073 for more details.
                  */

                boolean isUTurn = false;
                int uTurnType = Instruction.U_TURN_UNKNOWN;
                if (!Double.isNaN(prevInstructionPrevOrientation)
                        && prevInstruction.getDistance() < MAX_U_TURN_DISTANCE
                        && (sign < 0) == (prevInstruction.getSign() < 0)
                        && (Math.abs(sign) == Instruction.TURN_SLIGHT_RIGHT || Math.abs(sign) == Instruction.TURN_RIGHT || Math.abs(sign) == Instruction.TURN_SHARP_RIGHT)
                        && (Math.abs(prevInstruction.getSign()) == Instruction.TURN_SLIGHT_RIGHT || Math.abs(prevInstruction.getSign()) == Instruction.TURN_RIGHT || Math.abs(prevInstruction.getSign()) == Instruction.TURN_SHARP_RIGHT)
                        && candidateEdges.accept(edge, false) != candidateEdges.accept(edge, true)
                        && InstructionsHelper.isSameName(prevInstructionName, name)) {
                    // Chances are good that this is a u-turn, we only need to check if the orientation matches
                    GHPoint point = InstructionsHelper.getPointForOrientationCalculation(edge, nodeAccess);
                    double lat = point.getLat();
                    double lon = point.getLon();
                    double currentOrientation = AngleCalc.ANGLE_CALC.calcOrientation(prevLat, prevLon, lat, lon, false);

                    double diff = Math.abs(prevInstructionPrevOrientation - currentOrientation);
                    if (diff > (Math.PI * .9) && diff < (Math.PI * 1.1)) {
                        isUTurn = true;
                        if (sign < 0) {
                            uTurnType = Instruction.U_TURN_LEFT;
                        } else {
                            uTurnType = Instruction.U_TURN_RIGHT;
                        }
                    }
                }

                if (isUTurn) {
                    prevInstruction.setSign(uTurnType);
                    prevInstruction.setName(name);
                    prevInstructionNeedsNameFallback = false;
                } else {
                    boolean needsDeferredFallback = isBlank(name) && isLinkRoad(edge);

                    prevInstruction = new Instruction(sign, name, new PointList(10, nodeAccess.is3D()));
                    // Remember the orientation and name of the road, before doing this maneuver
                    prevInstructionPrevOrientation = prevOrientation;
                    prevInstructionName = prevName;
                    ways.add(prevInstruction);

                    prevInstructionNeedsNameFallback = needsDeferredFallback;
                }
                prevInstruction.setExtraInfo(STREET_REF, ref);
                prevInstruction.setExtraInfo(STREET_DESTINATION, destination);
                prevInstruction.setExtraInfo(STREET_DESTINATION_REF, destinationRef);
                prevInstruction.setExtraInfo(MOTORWAY_JUNCTION, motorwayJunction);
                prevInstruction.setExtraInfo("ferry", InstructionsHelper.createFerryInfo(roadEnv, prevRoadEnv));
            }
            // Update the prevName, since we don't always create an instruction on name changes the previous
            // name can be an old name. This leads to incorrect turn instructions due to name changes
            prevName = name;
            prevRoadEnv = roadEnv;
            prevDestinationAndRef = destination + destinationRef;
        }

        updatePointsAndInstruction(edge, wayGeo, prevEdgeId);

        if (wayGeo.size() <= 2) {
            doublePrevLat = prevLat;
            doublePrevLon = prevLon;
        } else {
            int beforeLast = wayGeo.size() - 2;
            doublePrevLat = wayGeo.getLat(beforeLast);
            doublePrevLon = wayGeo.getLon(beforeLast);
        }

        prevInRoundabout = isRoundabout;
        prevNode = baseNode;
        prevLat = adjLat;
        prevLon = adjLon;
        prevEdge = edge;
    }

    @Override
    public void finish() {
        if (prevInRoundabout) {
            // calc angle between roundabout entrance and finish
            double orientation = AngleCalc.ANGLE_CALC.calcOrientation(doublePrevLat, doublePrevLon, prevLat, prevLon);
            orientation = AngleCalc.ANGLE_CALC.alignOrientation(prevOrientation, orientation);
            double delta = (orientation - prevOrientation);
            RoundaboutInstruction roundaboutInstruction = (RoundaboutInstruction) prevInstruction;
            roundaboutInstruction.setRadian(delta);
            // no departure turn; direction comes from the geometry, or the entrance evidence
            applyRoundaboutDirection(roundaboutInstruction, Double.NaN);
        }

        Instruction finishInstruction = new FinishInstruction(nodeAccess, prevEdge.getAdjNode());
        // This is the heading how the edge ended
        finishInstruction.setExtraInfo("last_heading", AngleCalc.ANGLE_CALC.calcAzimuth(doublePrevLat, doublePrevLon, prevLat, prevLon));
        ways.add(finishInstruction);
    }

    private int getTurn(EdgeIteratorState edge, int baseNode, int prevNode, int adjNode, String name, String destinationAndRef) {
        if (edge.getEdge() == prevEdge.getEdge())
            // this is the simplest turn to recognize, a plain u-turn.
            return Instruction.U_TURN_UNKNOWN;
        RoadEnvironment roadEnv = edge.get(roadEnvEnc);
        if (InstructionsHelper.isToFerry(roadEnv, prevRoadEnv)) return Instruction.FERRY;

        GHPoint point = InstructionsHelper.getPointForOrientationCalculation(edge, nodeAccess);
        double lat = point.getLat();
        double lon = point.getLon();
        prevOrientation = AngleCalc.ANGLE_CALC.calcOrientation(doublePrevLat, doublePrevLon, prevLat, prevLon);
        int sign = InstructionsHelper.calculateSign(prevLat, prevLon, lat, lon, prevOrientation);

        InstructionsOutgoingEdges outgoingEdges = new InstructionsOutgoingEdges(prevEdge, edge, weighting, candidateEdges, maxSpeedEnc,
                roadClassEnc, roadClassLinkEnc, lanesEnc, allExplorer, nodeAccess, prevNode, baseNode, adjNode);
        int nrOfPossibleTurns = outgoingEdges.getAllowedTurns();

        // there is no other turn possible
        if (nrOfPossibleTurns <= 1) {
            if (Math.abs(sign) > 1 && outgoingEdges.getVisibleTurns() > 1 && !outgoingEdges.mergedOrSplitWay()
                    || InstructionsHelper.isFromFerry(roadEnv, prevRoadEnv)) {
                // This is an actual turn because |sign| > 1
                // There could be some confusion, if we would not create a turn instruction, even though it is the only
                // possible turn, also see #1048
                // TODO for motorways or trunks: merge left/right onto A4
                return sign;
            }
            return Instruction.IGNORE;
        }

        // Very certain, this is a turn
        if (Math.abs(sign) > 1) {
            // Don't show an instruction if the user is following a street, even though the street is
            // bending. We should only do this, if following the street is the obvious choice.
            if (InstructionsHelper.isSameName(name, prevName) && outgoingEdges.outgoingEdgesAreSlowerByFactor(2)
                    || InstructionsHelper.isFromFerry(roadEnv, prevRoadEnv)
                    || outgoingEdges.mergedOrSplitWay()) {
                return Instruction.IGNORE;
            }

            return sign;
        }

        /*
        The current state is a bit uncertain. So we are going more or less straight sign < 2
        So it really depends on the surrounding street if we need a turn instruction or not
        In most cases this will be a simple follow the current street and we don't necessarily
        need a turn instruction
         */
        if (prevEdge == null) {
            // TODO Should we log this case?
            return sign;
        }

        boolean outgoingEdgesAreSlower = outgoingEdges.outgoingEdgesAreSlowerByFactor(1);

        // There is at least one other possibility to turn, and we are almost going straight
        // Check the other turns if one of them is also going almost straight
        // If not, we don't need a turn instruction
        EdgeIteratorState otherContinue = outgoingEdges.getOtherContinue(prevLat, prevLon, prevOrientation);

        // Signs provide too less detail, so we use the delta for a precise comparison
        double delta = InstructionsHelper.calculateOrientationDelta(prevLat, prevLon, lat, lon, prevOrientation);

        if (InstructionsHelper.isFromFerry(roadEnv, prevRoadEnv))
            return Instruction.CONTINUE_ON_STREET;

        // This state is bad! Two streets are going more or less straight
        if (otherContinue != null) {
            // We are at a fork
            if (!InstructionsHelper.isSameName(name, prevName)
                    || !InstructionsHelper.isSameName(destinationAndRef, prevDestinationAndRef)
                    || InstructionsHelper.isSameName(otherContinue.getName(), prevName)
                    || !outgoingEdgesAreSlower) {

                final RoadClass roadClass = edge.get(roadClassEnc);
                final RoadClass prevRoadClass = prevEdge.get(roadClassEnc);
                final RoadClass otherRoadClass = otherContinue.get(roadClassEnc);
                final boolean link = edge.get(roadClassLinkEnc);
                final boolean prevLink = prevEdge.get(roadClassLinkEnc);
                final boolean otherLink = otherContinue.get(roadClassLinkEnc);
                // We know this is a fork, but we only need an instruction if highways are actually changing,
                // this approach only works for major roads, for minor roads it can be hard to differentiate easily in real life
                if (roadClass == RoadClass.MOTORWAY || roadClass == RoadClass.TRUNK || roadClass == RoadClass.PRIMARY || roadClass == RoadClass.SECONDARY || roadClass == RoadClass.TERTIARY) {
                    if ((roadClass == prevRoadClass && link == prevLink) && (otherRoadClass != prevRoadClass || otherLink != prevLink)) {
                        return Instruction.IGNORE;
                    }
                }

                GHPoint tmpPoint = InstructionsHelper.getPointForOrientationCalculation(otherContinue, nodeAccess);
                double otherDelta = InstructionsHelper.calculateOrientationDelta(prevLat, prevLon, tmpPoint.getLat(), tmpPoint.getLon(), prevOrientation);

                // This is required to avoid keep left/right on the motorway at off-ramps/motorway_links
                if (Math.abs(delta) < .1 /* ~5.7° */ && Math.abs(otherDelta) > .15 /* ~8.6° */ && InstructionsHelper.isSameName(name, prevName)) {
                    return Instruction.CONTINUE_ON_STREET;
                }

                if (otherDelta < delta) {
                    return Instruction.KEEP_LEFT;
                } else {
                    return Instruction.KEEP_RIGHT;
                }
            }
        }

        if (!outgoingEdgesAreSlower
                && !outgoingEdges.mergedOrSplitWay()
                && (Math.abs(delta) > .6 || outgoingEdges.isLeavingCurrentStreet(prevName, name))) {
            // Leave the current road -> create instruction
            return sign;
        }

        return Instruction.IGNORE;
    }

    private void updatePointsAndInstruction(EdgeIteratorState edge, PointList pl, int prevEdgeId) {
        // skip adjNode
        int len = pl.size() - 1;
        for (int i = 0; i < len; i++) {
            prevInstruction.getPoints().add(pl, i);
        }
        double newDist = edge.getDistance();
        prevInstruction.setDistance(newDist + prevInstruction.getDistance());
        // prevEdgeId is invalid at the start of every path, which avoids a turn time at a via point that the path time does not include
        prevInstruction.setTime(GHUtility.calcMillisWithTurnMillis(weighting, edge, false, prevEdgeId) + prevInstruction.getTime());
    }

    private void resetRoundaboutRotation() {
        roundaboutRotation = 0;
        roundaboutHeadingSet = false;
        roundaboutHasPoint = false;
        roundaboutEntranceDelta = Double.NaN;
    }

    /**
     * Add the signed, aligned heading change of this roundabout edge. Duplicate coordinates,
     * including the shared tower between consecutive edges, are skipped so they do not invent a heading.
     */
    private void accumulateRoundaboutRotation(PointList geometry) {
        for (int i = 0; i < geometry.size(); i++) {
            double lat = geometry.getLat(i);
            double lon = geometry.getLon(i);
            if (roundaboutHasPoint && lat == roundaboutPrevLat && lon == roundaboutPrevLon)
                continue;

            if (!roundaboutHasPoint) {
                roundaboutPrevLat = lat;
                roundaboutPrevLon = lon;
                roundaboutHasPoint = true;
                continue;
            }

            double heading = AngleCalc.ANGLE_CALC.calcOrientation(roundaboutPrevLat, roundaboutPrevLon, lat, lon);
            if (roundaboutHeadingSet) {
                double aligned = AngleCalc.ANGLE_CALC.alignOrientation(roundaboutHeading, heading);
                roundaboutRotation += aligned - roundaboutHeading;
                // store the normalized heading; alignOrientation only folds once, which is enough while the base stays in [-pi, pi]
                roundaboutHeading = heading;
            } else {
                roundaboutHeading = heading;
                roundaboutHeadingSet = true;
            }
            roundaboutPrevLat = lat;
            roundaboutPrevLon = lon;
        }
    }

    /**
     * Finite curvature above {@link #MIN_ROUNDABOUT_ROTATION} selects the direction. Its sign is negated because a leftward sweep is
     * counterclockwise, while {@link RoundaboutInstruction#setDirOfRotation} treats a positive value as clockwise.
     * With no such curvature the entrance and exit turns are applied unchanged, so a straight section can still
     * disagree with itself and leave the angle undefined.
     */
    private void applyRoundaboutDirection(RoundaboutInstruction instruction, double exitDelta) {
        if (Double.isFinite(roundaboutRotation) && Math.abs(roundaboutRotation) > MIN_ROUNDABOUT_ROTATION) {
            instruction.setDirOfRotation(-roundaboutRotation);
            return;
        }
        if (!Double.isNaN(roundaboutEntranceDelta))
            instruction.setDirOfRotation(roundaboutEntranceDelta);
        if (!Double.isNaN(exitDelta))
            instruction.setDirOfRotation(exitDelta);
    }

    private boolean isLinkRoad(EdgeIteratorState edge) {
        return edge.get(roadClassLinkEnc);
    }

    private boolean hasUsableRoadLabel(String name, String ref) {
        return !isBlank(name) || !isBlank(ref);
    }

    private boolean isMajorNonLinkRoad(EdgeIteratorState edge) {
        if (edge.get(roadClassLinkEnc)) return false;

        RoadClass rc = edge.get(roadClassEnc);
        return rc == RoadClass.MOTORWAY
                || rc == RoadClass.TRUNK
                || rc == RoadClass.PRIMARY
                || rc == RoadClass.SECONDARY
                || rc == RoadClass.TERTIARY;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private boolean hasDestinationInfo(Instruction instruction) {
        String destination = (String) instruction.getExtraInfoJSON().get(STREET_DESTINATION);
        String destinationRef = (String) instruction.getExtraInfoJSON().get(STREET_DESTINATION_REF);
        String motorwayJunction = (String) instruction.getExtraInfoJSON().get(MOTORWAY_JUNCTION);

        return !isBlank(destination) || !isBlank(destinationRef) || !isBlank(motorwayJunction);
    }

}
