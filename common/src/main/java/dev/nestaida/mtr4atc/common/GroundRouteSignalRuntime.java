package dev.nestaida.mtr4atc.common;
import java.nio.charset.StandardCharsets;import java.util.*;
/** Binds configured transponder crossings to ground-owned route locking and aspect selection. */
public final class GroundRouteSignalRuntime {
 private final GroundInterlocking interlocking;private final Map<String,Plan> byTransponder=new HashMap<>(),byRoute=new HashMap<>();private final Map<String,Set<String>> enteredRoutes=new HashMap<>();
 public GroundRouteSignalRuntime(GroundInterlocking interlocking){this.interlocking=Objects.requireNonNull(interlocking);}
 public synchronized void register(String transponderId,GroundRoute route,BlockSectionId protectedSection,BlockSectionId nextSection,SignalOutputTable outputs){
  if(transponderId==null||transponderId.isBlank())throw new IllegalArgumentException("Transponder ID must not be blank");
  Objects.requireNonNull(route);Objects.requireNonNull(protectedSection);Objects.requireNonNull(outputs);
  if(byTransponder.containsKey(transponderId)||byRoute.containsKey(route.id()))throw new IllegalArgumentException("Transponder or route already configured");
  if(!route.sections().contains(protectedSection))throw new IllegalArgumentException("Protected section must be included in the reserved route");
  if(nextSection!=null&&route.sections().contains(nextSection))throw new IllegalArgumentException("Look-ahead section must be outside the reserved route");
  interlocking.get(protectedSection);if(nextSection!=null)interlocking.get(nextSection);interlocking.registerRoute(route);
  Plan plan=new Plan(transponderId,route,protectedSection,nextSection,new GroundSignalController(interlocking,outputs));byTransponder.put(transponderId,plan);byRoute.put(route.id(),plan);
 }
 public synchronized boolean isConfigured(String routeId){return byRoute.containsKey(routeId);}
 public synchronized boolean isTransponderConfigured(String transponderId){return byTransponder.containsKey(transponderId);}
 public synchronized boolean isActive(String routeId){return interlocking.isRouteActive(routeId);}
 public synchronized void unregister(String routeId){Plan p=byRoute.get(routeId);if(p==null)return;interlocking.unregisterRoute(routeId);byRoute.remove(routeId);byTransponder.remove(p.transponderId);enteredRoutes.values().forEach(ids->ids.remove(routeId));enteredRoutes.values().removeIf(Set::isEmpty);}
 /** Null means no configured route; callers may then use the transponder's fixed fallback value. */
 public synchronized Integer crossing(String transponderId,String dimension,long consistId){Plan p=byTransponder.get(transponderId);if(p==null)return null;boolean reserved=interlocking.reserveRoute(p.route.id(),owner(dimension,consistId));return p.controller.output(p.protectedSection,p.nextSection,true,reserved).value();}
 /** Release only after the consist has occupied the route and its full footprint has left it. */
 public synchronized void onSnapshot(String dimension,long consistId,Set<BlockSectionId> occupiedSections){
  String key=dimension+"#"+consistId;Set<String> entered=enteredRoutes.computeIfAbsent(key,ignored->new HashSet<>());
  for(Plan p:byRoute.values()){boolean inside=p.route.sections().stream().anyMatch(occupiedSections::contains);if(inside)entered.add(p.route.id());else if(entered.remove(p.route.id()))interlocking.releaseRoute(p.route.id(),owner(dimension,consistId));}
  if(entered.isEmpty())enteredRoutes.remove(key);
 }
 public synchronized void clear(){byTransponder.clear();byRoute.clear();enteredRoutes.clear();}
 private static UUID owner(String dimension,long consistId){return UUID.nameUUIDFromBytes((dimension+"#"+consistId).getBytes(StandardCharsets.UTF_8));}
 private record Plan(String transponderId,GroundRoute route,BlockSectionId protectedSection,BlockSectionId nextSection,GroundSignalController controller){}
}