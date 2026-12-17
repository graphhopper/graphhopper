# Deploy Guide

This guide is written for everyone interested in deploying graphhopper on a server.

## Basics

See the [installation section](../../README.md#installation) on how to start the server.

Then you can embed these commands in a shell script and use this from e.g. [Docker](../../README.md#docker) or systemd.

For production usage you have a web service included where you can use [this configuration](https://raw.githubusercontent.com/graphhopper/graphhopper/master/config-example.yml)
Increase the -Xmx/-Xms parameters of the command accordingly.

You can reduce the memory requirements for the import step when you run the `import` command explicitly before the `server` command:

```
java --enable-native-access=ALL-UNNAMED [options] -jar *.jar import config.yml
java --enable-native-access=ALL-UNNAMED [options] -jar *.jar server config.yml # calls the import command implicitly, if not done before
```

A good estimation for the `-Xmx` value in the server command is "size of graph-cache minus the geometry file".
The import command typically requires much higher values for `-Xmx`, especially when CH is enabled.
For the server command it is also recommended to use the same value for `-Xms` as you use for `-Xmx`.

To further reduce memory usage for `import` try a special garbage collector (GC): `-XX:+UseParallelGC`.

However after the import, for serving the routing requests GCs like ZGC or Shenandoah could be better than 
the default G1 as those are optimized for JVMs with bigger heaps (>32GB) and low pauses.
They can be enabled with `-XX:+UseZGC` or `-XX:+UseShenandoahGC`. Please note that especially ZGC and G1 require quite a
bit memory additionally to the heap and so sometimes overall speed could be increased when lowering the `Xmx` value.

We do not recommend the default G1 GC for GraphHopper, as without careful alignment of the segment size in DataAccess 
(`graph.dataaccess.segment_size`) and the heap region size, G1's humongous allocations can waste large amounts of memory
on filler objects. See for example: https://www.oracle.com/technical-resources/articles/java/g1gc.html 

If you want to support none-CH requests you should consider enabling landmarks or limit requests to a
certain distance via `routing.non_ch.max_waypoint_distance` (in meter, default is 1) or
to a node count via `routing.max_visited_nodes`.
Otherwise it might require lots of RAM per request! See [#734](https://github.com/graphhopper/graphhopper/issues/734).

### API Tokens

The GraphHopper Maps UI uses the [GraphHopper Directions API](https://docs.graphhopper.com/#tag/Geocoding-API) for geocoding.
To be able to use the autocomplete feature of the point inputs you get your API Token at
[graphhopper.com](https://www.graphhopper.com/) and set this in the config.js file, see
web-bundle/src/main/resources/com/graphhopper/maps/config.js

The Maps UI also uses [Omniscale](http://omniscale.com/) and [Thunderforest](http://thunderforest.com/) as layer service.
You can get a plan there too and set the API keys in the config.js file.


## Worldwide Setup

GraphHopper can handle the world-wide [OpenStreetMap road network](http://planet.osm.org/).

As of November 2026 the graph has around 590M edges (205M for Europe). Measured with car, bike and foot profiles,
elevation (pmtiles zoom 11) and `prepare.subnetworks.threads: 1`:

 * without CH: 64GB RAM with `-Xmx52g` and `graph.dataaccess.default_type: FOREIGN_MMAP`, import takes ~16h.
   More heap is slower as less memory is left for the page cache. With ~128GB RAM and `FOREIGN_ANON` it takes ~4.5h.
 * with CH for car (turn costs): 128GB RAM with `-Xmx70g`, `graph.dataaccess.default_type: FOREIGN_ANON`,
   `graph.dataaccess.type.shortcuts_.*: FOREIGN_MMAP` and `graph.dataaccess.type.nodes_ch.*: FOREIGN_MMAP`.
   Import plus CH preparation takes ~33h. Europe needs 40GB RAM (`-Xmx22g`) and ~6.5h.

The JVM options `-XX:MinHeapFreeRatio=5 -XX:MaxHeapFreeRatio=10 -XX:G1PeriodicGCInterval=30000` reduce memory usage.
More profiles need more memory, see [#3053](https://github.com/graphhopper/graphhopper/issues/3053).

Running the LM preparation for the car profile needs ~80GB RAM and
the additional LM preparation takes ~4 hours.

It is also possible to add CH/LM preparations for existing profiles after the initial import.
Adding or modifying profiles is not possible and you need to run a new import instead.

### System tuning

Avoid swapping e.g. on linux via `vm.swappiness=0` in /etc/sysctl.conf. See some tuning discussion in the answers [here](http://stackoverflow.com/q/38905739/194609).

#### MMAP or PMTiles Elevation Data

Ensure `/proc/sys/vm/max_map_count` is enough or set it via `sysctl -w vm.max_map_count=4194304`. 
For MMAP see #1866 and for pmtiles elevation data see #3391.

