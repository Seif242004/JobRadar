import { type Blip, RADAR_COLORS, SCOPE_COLORS, sweepAngleAt } from './geometry';
import { BLIP_FRAGMENT, BLIP_VERTEX, SCOPE_FRAGMENT, SCOPE_VERTEX } from './shaders';

/** True when the browser can create a WebGL2 context. Cached: creating contexts is not free. */
let support: boolean | undefined;
export function supportsWebGL2(): boolean {
  if (support !== undefined) return support;
  try {
    if (typeof WebGL2RenderingContext === 'undefined') return (support = false);
    const canvas = document.createElement('canvas');
    const gl = canvas.getContext('webgl2');
    support = gl !== null;
    gl?.getExtension('WEBGL_lose_context')?.loseContext();
  } catch {
    support = false;
  }
  return support;
}

function compile(gl: WebGL2RenderingContext, type: number, source: string): WebGLShader {
  const shader = gl.createShader(type);
  if (!shader) throw new Error('createShader failed');
  gl.shaderSource(shader, source);
  gl.compileShader(shader);
  if (!gl.getShaderParameter(shader, gl.COMPILE_STATUS)) {
    const log = gl.getShaderInfoLog(shader);
    gl.deleteShader(shader);
    throw new Error(`Shader compile failed: ${log ?? 'unknown error'}`);
  }
  return shader;
}

function link(gl: WebGL2RenderingContext, vs: string, fs: string): WebGLProgram {
  const program = gl.createProgram();
  const v = compile(gl, gl.VERTEX_SHADER, vs);
  const f = compile(gl, gl.FRAGMENT_SHADER, fs);
  gl.attachShader(program, v);
  gl.attachShader(program, f);
  gl.linkProgram(program);
  gl.deleteShader(v);
  gl.deleteShader(f);
  if (!gl.getProgramParameter(program, gl.LINK_STATUS)) {
    throw new Error(`Program link failed: ${gl.getProgramInfoLog(program) ?? 'unknown error'}`);
  }
  return program;
}

/** Floats per blip in the interleaved vertex buffer: pos(2) size(1) color(3) intensity(1) bearing(1) highlight(1). */
const STRIDE = 9;

/**
 * Owns the WebGL2 context for one canvas. React hands it blips and options; it never touches the
 * DOM beyond the canvas. Animation runs on requestAnimationFrame, which browsers pause in
 * background tabs; with reduced motion it renders a single still frame per change.
 */
export class RadarGl {
  private readonly gl: WebGL2RenderingContext;
  private readonly scope: WebGLProgram;
  private readonly blipProgram: WebGLProgram;
  private readonly scopeVao: WebGLVertexArrayObject;
  private readonly blipVao: WebGLVertexArrayObject;
  private readonly blipBuffer: WebGLBuffer;
  private readonly scopeUniforms: Record<string, WebGLUniformLocation | null>;
  private readonly blipUniforms: Record<string, WebGLUniformLocation | null>;
  private blipCount = 0;
  private rings: number[] = [];
  private frame = 0;
  private motion = true;
  private pixelRatio = 1;
  private disposed = false;

  constructor(private readonly canvas: HTMLCanvasElement) {
    const gl = canvas.getContext('webgl2', { antialias: true, premultipliedAlpha: true, alpha: true });
    if (!gl) throw new Error('WebGL2 unavailable');
    this.gl = gl;

    this.scope = link(gl, SCOPE_VERTEX, SCOPE_FRAGMENT);
    this.blipProgram = link(gl, BLIP_VERTEX, BLIP_FRAGMENT);

    // Scope: one triangle that covers the viewport.
    this.scopeVao = gl.createVertexArray();
    gl.bindVertexArray(this.scopeVao);
    const tri = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, tri);
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW);
    const scopePos = gl.getAttribLocation(this.scope, 'a_position');
    gl.enableVertexAttribArray(scopePos);
    gl.vertexAttribPointer(scopePos, 2, gl.FLOAT, false, 0, 0);

    // Blips: interleaved dynamic buffer.
    this.blipVao = gl.createVertexArray();
    gl.bindVertexArray(this.blipVao);
    this.blipBuffer = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, this.blipBuffer);
    const bytes = STRIDE * 4;
    const attrib = (name: string, size: number, offset: number) => {
      const loc = gl.getAttribLocation(this.blipProgram, name);
      if (loc < 0) return;
      gl.enableVertexAttribArray(loc);
      gl.vertexAttribPointer(loc, size, gl.FLOAT, false, bytes, offset * 4);
    };
    attrib('a_position', 2, 0);
    attrib('a_size', 1, 2);
    attrib('a_color', 3, 3);
    attrib('a_intensity', 1, 6);
    attrib('a_bearing', 1, 7);
    attrib('a_highlight', 1, 8);
    gl.bindVertexArray(null);

    const uni = (p: WebGLProgram, names: string[]) =>
      Object.fromEntries(names.map((n) => [n, gl.getUniformLocation(p, n)]));
    this.scopeUniforms = uni(this.scope, [
      'u_resolution',
      'u_sweep',
      'u_motion',
      'u_rings',
      'u_ringCount',
      'u_background',
      'u_ring',
      'u_sweepColor',
    ]);
    this.blipUniforms = uni(this.blipProgram, ['u_pixelRatio', 'u_sweep', 'u_motion']);

    gl.enable(gl.BLEND);
    gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
  }

  setBlips(blips: Blip[], highlightId: string | null) {
    const data = new Float32Array(blips.length * STRIDE);
    blips.forEach((b, i) => {
      const o = i * STRIDE;
      const [r, g, bl] = RADAR_COLORS[b.band];
      data.set([b.x, b.y, b.size, r, g, bl, b.intensity, b.bearing, b.id === highlightId ? 1 : 0], o);
    });
    const gl = this.gl;
    gl.bindBuffer(gl.ARRAY_BUFFER, this.blipBuffer);
    gl.bufferData(gl.ARRAY_BUFFER, data, gl.DYNAMIC_DRAW);
    this.blipCount = blips.length;
    if (!this.motion) this.draw(0);
  }

  setRings(radii: number[]) {
    this.rings = radii.slice(0, 6);
    if (!this.motion) this.draw(0);
  }

  /** Matches the drawing buffer to the CSS size times devicePixelRatio. */
  resize(cssSize: number, pixelRatio: number) {
    this.pixelRatio = pixelRatio;
    const size = Math.max(1, Math.round(cssSize * pixelRatio));
    if (this.canvas.width !== size || this.canvas.height !== size) {
      this.canvas.width = size;
      this.canvas.height = size;
    }
    if (!this.motion) this.draw(0);
  }

  start(motion: boolean) {
    this.motion = motion;
    cancelAnimationFrame(this.frame);
    if (!motion) {
      this.draw(0);
      return;
    }
    const loop = (t: number) => {
      if (this.disposed) return;
      this.draw(sweepAngleAt(t));
      this.frame = requestAnimationFrame(loop);
    };
    this.frame = requestAnimationFrame(loop);
  }

  private draw(sweep: number) {
    const gl = this.gl;
    if (gl.isContextLost()) return;
    const { width, height } = this.canvas;
    gl.viewport(0, 0, width, height);
    gl.clearColor(0, 0, 0, 0);
    gl.clear(gl.COLOR_BUFFER_BIT);
    const motion = this.motion ? 1 : 0;

    gl.useProgram(this.scope);
    const s = this.scopeUniforms;
    gl.uniform2f(s.u_resolution ?? null, width, height);
    gl.uniform1f(s.u_sweep ?? null, sweep);
    gl.uniform1f(s.u_motion ?? null, motion);
    const ringData = new Float32Array(6);
    ringData.set(this.rings);
    gl.uniform1fv(s.u_rings ?? null, ringData);
    gl.uniform1i(s.u_ringCount ?? null, this.rings.length);
    gl.uniform3fv(s.u_background ?? null, SCOPE_COLORS.background);
    gl.uniform3fv(s.u_ring ?? null, SCOPE_COLORS.ring);
    gl.uniform3fv(s.u_sweepColor ?? null, SCOPE_COLORS.sweep);
    gl.bindVertexArray(this.scopeVao);
    gl.drawArrays(gl.TRIANGLES, 0, 3);

    if (this.blipCount > 0) {
      gl.useProgram(this.blipProgram);
      const b = this.blipUniforms;
      gl.uniform1f(b.u_pixelRatio ?? null, this.pixelRatio);
      gl.uniform1f(b.u_sweep ?? null, sweep);
      gl.uniform1f(b.u_motion ?? null, motion);
      gl.bindVertexArray(this.blipVao);
      gl.drawArrays(gl.POINTS, 0, this.blipCount);
    }
    gl.bindVertexArray(null);
  }

  dispose() {
    this.disposed = true;
    cancelAnimationFrame(this.frame);
    const gl = this.gl;
    gl.deleteProgram(this.scope);
    gl.deleteProgram(this.blipProgram);
    gl.deleteBuffer(this.blipBuffer);
    gl.deleteVertexArray(this.scopeVao);
    gl.deleteVertexArray(this.blipVao);
  }
}
