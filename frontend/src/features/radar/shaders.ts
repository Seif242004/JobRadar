/**
 * GLSL ES 3.00 shaders for the radar. Two passes:
 *  1. scope: a full-screen triangle; the fragment shader draws the disc, age rings, crosshair and
 *     the rotating sweep with its phosphor trail, all analytically (no textures).
 *  2. blips: one point sprite per posting; size and brightness come from fit, colour from band,
 *     and each blip flares briefly as the sweep passes its bearing.
 */

export const SCOPE_VERTEX = /* glsl */ `#version 300 es
in vec2 a_position;
void main() {
  gl_Position = vec4(a_position, 0.0, 1.0);
}
`;

export const SCOPE_FRAGMENT = /* glsl */ `#version 300 es
precision highp float;

uniform vec2 u_resolution;   // drawing buffer size in pixels (square)
uniform float u_sweep;       // sweep bearing in radians, clockwise from north
uniform float u_motion;      // 1 = animated sweep, 0 = reduced motion (no trail)
uniform float u_rings[6];    // ring radii in unit-disc space
uniform int u_ringCount;
uniform vec3 u_background;
uniform vec3 u_ring;
uniform vec3 u_sweepColor;

out vec4 outColor;

const float TAU = 6.28318530718;

void main() {
  // Unit-disc coordinates: centre (0,0), rim at 1, +y north.
  vec2 p = (gl_FragCoord.xy - 0.5 * u_resolution) / (0.5 * min(u_resolution.x, u_resolution.y));
  float r = length(p);
  float px = 2.0 / min(u_resolution.x, u_resolution.y);         // one pixel in unit space

  float disc = 1.0 - smoothstep(1.0 - px, 1.0 + px, r);
  if (disc <= 0.0) { outColor = vec4(0.0); return; }

  // Base: a flat panel with a barely visible lift in the middle.
  vec3 color = u_background + vec3(0.035) * (1.0 - r) * (1.0 - r);

  float bearing = atan(p.x, p.y);
  if (bearing < 0.0) bearing += TAU;

  // Range rings: one-pixel hairlines.
  float grid = 0.0;
  for (int i = 0; i < 6; i++) {
    if (i >= u_ringCount) break;
    grid = max(grid, 0.85 * (1.0 - smoothstep(0.35 * px, 1.1 * px, abs(r - u_rings[i]))));
  }
  // Bearing spokes every 30 degrees, stronger on the four axes; distance measured across the spoke.
  float step30 = TAU / 12.0;
  float a30 = abs(mod(bearing + 0.5 * step30, step30) - 0.5 * step30) * r;
  float axis = abs(mod(bearing + 0.25 * TAU, 0.25 * TAU) - 0.125 * TAU);
  float onAxis = 1.0 - step(0.01, abs(axis - 0.125 * TAU));
  float spoke = (1.0 - smoothstep(0.3 * px, 1.0 * px, a30)) * mix(0.35, 0.7, onAxis) * step(0.03, r);
  grid = max(grid, spoke);
  // Rim scale: short ticks every 5 degrees, longer every 30.
  float step5 = TAU / 72.0;
  float a5 = abs(mod(bearing + 0.5 * step5, step5) - 0.5 * step5) * r;
  float minor = (1.0 - smoothstep(0.3 * px, 1.0 * px, a5)) * step(0.965, r) * 0.6;
  float major = (1.0 - smoothstep(0.3 * px, 1.0 * px, a30)) * step(0.935, r);
  grid = max(grid, max(minor, major));
  // Rim.
  grid = max(grid, 1.0 - smoothstep(0.0, 1.5 * px, abs(r - (1.0 - 1.5 * px))));
  color = mix(color, u_ring, clamp(grid, 0.0, 1.0));

  // Sweep: how far behind the line this fragment is, then a thin line and a soft afterglow.
  float lag = mod(u_sweep - bearing, TAU);               // 0 at the line, grows behind it
  float trail = exp(-lag * 3.2) * step(lag, 2.2) * u_motion;
  float line = (1.0 - smoothstep(0.4 * px, 1.3 * px, lag * r)) * step(lag, 1.0) * u_motion;
  color += u_sweepColor * (trail * 0.16 + line * 0.6) * smoothstep(0.0, 0.05, r);

  // Centre mark.
  color = mix(color, u_sweepColor, 1.0 - smoothstep(0.008, 0.008 + 1.2 * px, r));

  outColor = vec4(color * disc, disc);
}
`;

export const BLIP_VERTEX = /* glsl */ `#version 300 es
in vec2 a_position;     // unit-disc coordinates
in float a_size;        // CSS pixels
in vec3 a_color;
in float a_intensity;   // 0..1 from fit
in float a_bearing;
in float a_highlight;   // 1 for the hovered/focused blip

uniform float u_pixelRatio;
uniform float u_sweep;
uniform float u_motion;

out vec3 v_color;
out float v_intensity;
out float v_flare;
out float v_highlight;

const float TAU = 6.28318530718;

void main() {
  float lag = mod(u_sweep - a_bearing, TAU) / TAU;   // 0 right after the sweep passes
  float flare = mix(0.6, 0.45 + 0.55 * exp(-lag * 7.0), u_motion);
  v_color = a_color;
  v_intensity = a_intensity;
  v_flare = flare;
  v_highlight = a_highlight;
  gl_Position = vec4(a_position, 0.0, 1.0);
  // The sprite is larger than the dot to leave room for the glow.
  gl_PointSize = a_size * u_pixelRatio * (2.0 + 0.3 * flare + 1.2 * a_highlight);
}
`;

export const BLIP_FRAGMENT = /* glsl */ `#version 300 es
precision highp float;

in vec3 v_color;
in float v_intensity;
in float v_flare;
in float v_highlight;

out vec4 outColor;

void main() {
  // Distance from the sprite centre, 0..1 at the sprite edge.
  float d = length(gl_PointCoord - 0.5) * 2.0;
  float dotRadius = 0.42 / (1.0 + 0.45 * v_highlight);
  float core = (1.0 - smoothstep(dotRadius - 0.08, dotRadius, d)) * v_flare;
  float glow = exp(-d * d * 9.0) * 0.5 * v_flare;
  float ring = v_highlight * (1.0 - smoothstep(0.02, 0.06, abs(d - 0.8)));

  float alpha = clamp(core * (0.55 + 0.45 * v_intensity) + glow * v_intensity * 0.5 + ring, 0.0, 1.0);
  vec3 color = mix(v_color, vec3(1.0), core * 0.1 * v_intensity + ring * 0.6);
  outColor = vec4(color * alpha, alpha);   // premultiplied
}
`;
