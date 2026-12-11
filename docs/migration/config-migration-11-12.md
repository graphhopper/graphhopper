# jvm parameter

Because of #3352 it is best to reduce the Xmx value to a lower value.
Basically "size of graph-cache minus the geometry file".

# mtb_access and racingbike_access

Both were removed as they are identical to bike_access now. Use bike_access in graph.encoded_values and in custom models.
bike.json and racingbike.json block stiles, kissing gates and turnstiles via `barrier == STILE`, so add barrier to graph.encoded_values.

# vehicle access is an enum

`car_access`, `bike_access`, `foot_access` etc. are no longer boolean but the enum VehicleAccess with a value per
direction (NO, YES, DESIGNATED, DISMOUNT, USE_SIDEPATH, DESTINATION, CUSTOMERS, DELIVERY, PRIVATE, MILITARY,
AGRICULTURAL, FORESTRY).

Change custom models as follows:

```
{ "if": "!car_access", "multiply_by": "0" }            ->  { "if": "car_access == NO", "multiply_by": "0" }
{ "if": "bike_access", "multiply_by": "bike_priority" } ->  { "if": "bike_access != NO", "multiply_by": "bike_priority" }
```

`bike_access == DISMOUNT` means the bike is pushed. Against a oneway this replaces the pair
`!bike_access && backward_bike_access`:

```
{ "if": "bike_access == DISMOUNT && backward_bike_access != DISMOUNT", "multiply_by": "0.5" }
```

`bike_road_access`, `foot_road_access` and `hgv_road_access` were merged into `bike_access`, `foot_access` and
`hgv_access`. Replace the old names in graph.encoded_values, they are rejected there. Custom models and path details
still accept them as alias. A rule like `bike_road_access == NO` is no longer necessary and MISSING no longer exists
(untagged is YES).
Like every vehicle access, `foot_access` and `bike_access` store PRIVATE only if allowed, otherwise it is NO. So a
rule like `foot_road_access == PRIVATE` needs `foot_access|block_private=false` (same for car_access). bus_access,
hgv_access and hov_access have no block_private, use e.g. `hgv_access|allow=delivery;private` to keep DELIVERY and
PRIVATE, see truck.json and hgv_avoid_private_etc.json. `road_access` is unchanged.

Java: `getBooleanEncodedValue(VehicleAccess.key("car"))` -> `getEnumEncodedValue(VehicleAccess.key("car"), VehicleAccess.class)`.
