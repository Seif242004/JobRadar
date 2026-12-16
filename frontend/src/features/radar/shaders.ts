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

  // Base: a faint radial lift towards the centre, like a lit CRT.
  vec3 color = u_background * (1.0 + 0.35 * (1.0 - r));

  // Age rings.
  float rings = 0.0;
  for (int i = 0; i < 6; i++) {
    if (i >= u_ringCount) break;
    rings = max(rings, 1.0 - smoothstep(0.0, 1.4 * px, abs(r - u_rings[i])));
  }
  // Rim.
  rings = max(rings, 1.0 - smoothstep(0.0, 2.0 * px, abs(r - (1.0 - 1.5 * px))));
  // Crosshair, fading out towards the rim.
  float cross = (1.0 - smoothstep(0.0, px, min(abs(p.x), abs(p.y)))) * (1.0 - r) * 0.7;
  color = mix(color, u_ring, clamp(rings * 0.9 + cross, 0.0, 1.0));

  // Sweep: bearing of this fragment, then how far behind the sweep line it is.
  float bearing = atan(p.x, p.y);
  if (bearing < 0.0) bearing += TAU;
  float lag = mod(u_sweep - bearing, TAU);               // 0 at the line, grows behind it
  float trail = exp(-lag * 4.2) * u_motion;               // phosphor afterglow
  float line = (1.0 - smoothstep(0.0, 1.6 * px, lag * r)) * step(lag, 1.0) * u_motion;
  color += u_sweepColor * (trail * 0.28 + line * 0.75) * smoothstep(0.0, 0.08, r);

  // Centre mark.
  color = mix(color, u_sweepColor, 1.0 - smoothstep(0.012, 0.012 + 1.5 * px, r));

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
  float flare = mix(0.35, exp(-lag * 9.0), u_motion);
  v_color = a_color;
  v_intensity = a_intensity;
  v_flare = flare;
  v_highlight = a_highlight;
  gl_Position = vec4(a_position, 0.0, 1.0);
  // The sprite is larger than the dot to leave room for the glow.
  gl_PointSize = a_size * u_pixelRatio * (2.6 + 0.6 * flare + 1.2 * a_highlight);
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
  float dotRadius = 0.38 / (1.0 + 0.45 * v_highlight);
  float core = 1.0 - smoothstep(dotRadius - 0.06, dotRadius, d);
  float glow = exp(-d * d * 5.0) * (0.25 + 0.75 * v_flare);
  float ring = v_highlight * (1.0 - smoothstep(0.02, 0.06, abs(d - 0.8)));

  float alpha = clamp(core * (0.55 + 0.45 * v_intensity) + glow * v_intensity * 0.9 + ring, 0.0, 1.0);
  vec3 color = mix(v_color, vec3(1.0), core * 0.18 * v_intensity + ring * 0.6);
  outColor = vec4(color * alpha, alpha);   // premultiplied
}
`;
