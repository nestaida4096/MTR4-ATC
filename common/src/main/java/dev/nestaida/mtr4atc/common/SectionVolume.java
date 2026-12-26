package dev.nestaida.mtr4atc.common;
import java.util.Objects;
/** Loaded ground-side detection volume for one section. */
public record SectionVolume(String dimension,BlockSectionId sectionId,double minX,double minY,double minZ,double maxX,double maxY,double maxZ) {
 public SectionVolume {
  Objects.requireNonNull(dimension); Objects.requireNonNull(sectionId);
  if(dimension.isBlank()||!Double.isFinite(minX)||!Double.isFinite(minY)||!Double.isFinite(minZ)||!Double.isFinite(maxX)||!Double.isFinite(maxY)||!Double.isFinite(maxZ)||minX>maxX||minY>maxY||minZ>maxZ) throw new IllegalArgumentException("Invalid section volume");
 }
 public boolean contains(Vec3 p){return p.x()>=minX&&p.x()<=maxX&&p.y()>=minY&&p.y()<=maxY&&p.z()>=minZ&&p.z()<=maxZ;}
}
