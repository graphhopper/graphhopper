# jvm parameter

Because of #3352 it is best to reduce the Xmx value to a lower value.
Basically "size of graph-cache minus the geometry file".
# mtb_access and racingbike_access

Both were removed as they are identical to bike_access now. Use bike_access in graph.encoded_values and in custom models.
bike.json and racingbike.json block stiles, kissing gates and turnstiles via `barrier == STILE`, so add barrier to graph.encoded_values.
