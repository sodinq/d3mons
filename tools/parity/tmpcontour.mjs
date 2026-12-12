import { contours } from "d3-contour";
const w = 12, h = 9;
const values = Array.from({length: w*h}, (_, i) => {
  const x = i % w, y = (i / w) | 0;
  return Math.sin(x*0.7)*Math.cos(y*0.9) + 0.15*x - 0.08*y;
});
for (const t of [-0.3, 0]) {
  const c = contours().size([w,h]).thresholds([t])(values)[0];
  console.log("threshold", t, "polygons", c.coordinates.length);
  c.coordinates.forEach((poly, p) => poly.forEach((ring, r) => console.log(" poly", p, "ring", r, "n", ring.length, ring.slice(0,3).map(q=>q.join(",")).join(";"))));
}
