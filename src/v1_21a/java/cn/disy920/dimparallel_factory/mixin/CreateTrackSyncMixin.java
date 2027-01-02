package cn.disy920.dimparallel_factory.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;
import java.util.Set;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

// Keep packet selection and payload append together. serverTick sends after the worker barrier.
@Pseudo
@Mixin(targets = "com.simibubi.create.content.trains.graph.TrackGraphSync", remap = false)
abstract class CreateTrackSyncMixin {
    @WrapMethod(method = {"nodeAdded", "nodeRemoved"})
    private void dimparallel_factory$node(TrackGraph graph, TrackNode node, Operation<Void> original) {
        synchronized (this) {
            original.call(graph, node);
        }
    }

    @WrapMethod(method = {"pointAdded", "pointRemoved"})
    private void dimparallel_factory$point(TrackGraph graph, TrackEdgePoint point, Operation<Void> original) {
        synchronized (this) {
            original.call(graph, point);
        }
    }

    @WrapMethod(method = "graphRemoved")
    private void dimparallel_factory$removed(TrackGraph graph, Operation<Void> original) {
        synchronized (this) {
            original.call(graph);
        }
    }

    @WrapMethod(method = "graphSplit")
    private void dimparallel_factory$split(TrackGraph graph, Set<TrackGraph> others, Operation<Void> original) {
        synchronized (this) {
            original.call(graph, others);
        }
    }

    @WrapMethod(method = {"edgeAdded", "edgeDataChanged(Lcom/simibubi/create/content/trains/graph/TrackGraph;"
        + "Lcom/simibubi/create/content/trains/graph/TrackNode;Lcom/simibubi/create/content/trains/graph/TrackNode;"
        + "Lcom/simibubi/create/content/trains/graph/TrackEdge;)V"})
    private void dimparallel_factory$edge(TrackGraph graph, TrackNode a, TrackNode b, TrackEdge edge, Operation<Void> original) {
        synchronized (this) {
            original.call(graph, a, b, edge);
        }
    }

    @WrapMethod(method = "edgeDataChanged(Lcom/simibubi/create/content/trains/graph/TrackGraph;"
        + "Lcom/simibubi/create/content/trains/graph/TrackNode;Lcom/simibubi/create/content/trains/graph/TrackNode;"
        + "Lcom/simibubi/create/content/trains/graph/TrackEdge;Lcom/simibubi/create/content/trains/graph/TrackEdge;)V")
    private void dimparallel_factory$bothEdges(TrackGraph graph, TrackNode a, TrackNode b, TrackEdge edge,
            TrackEdge reverse, Operation<Void> original) {
        synchronized (this) {
            original.call(graph, a, b, edge, reverse);
        }
    }
}
