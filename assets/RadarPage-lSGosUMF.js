import{j as t,a as m,h as B}from"./query-ar6LKRed.js";import{u as Y,f as X,L}from"./react-LIr4aOse.js";import{e as y,c as z,a as K,f as j,d as P,q as T,g as Q,h as J,j as Z,k as N,G as ee,E as te,B as F}from"./index-yg_KjNlV.js";import{m as M}from"./matching-Dzjfh2e4.js";import{b as D,a as se}from"./bands-D9adGV0w.js";import{F as ae}from"./FitScore-CaMNUUVX.js";import{E as re}from"./EmptyState-CXrhbX4l.js";import{P as ie,a as U}from"./Page-Ccr9VJD3.js";import{u as oe,P as ne}from"./PullIndicator-DY5YjzIr.js";import{S}from"./Skeleton-C7wx4_ey.js";import{u as le}from"./useProfile-CCL8gsus.js";import{R as C,b as k,s as ce,t as de,D as G,r as ue,c as $,S as fe,d as q,a as me}from"./ScopeBackdrop-Ba8JEcBO.js";function V({band:a,className:s}){return t.jsxs("span",{className:z("inline-flex items-center gap-1.5 text-sm font-medium",se[a],s),children:[t.jsx("span",{"aria-hidden":!0,className:"size-2 rounded-full",style:{background:D[a]}}),y.bands[a]]})}const he=`#version 300 es
in vec2 a_position;
void main() {
  gl_Position = vec4(a_position, 0.0, 1.0);
}
`,pe=`#version 300 es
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
`,ge=`#version 300 es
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
`,xe=`#version 300 es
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
`;let A;function ve(){if(A!==void 0)return A;try{if(typeof WebGL2RenderingContext>"u")return A=!1;const s=document.createElement("canvas").getContext("webgl2");A=s!==null,s?.getExtension("WEBGL_lose_context")?.loseContext()}catch{A=!1}return A}function O(a,s,e){const r=a.createShader(s);if(!r)throw new Error("createShader failed");if(a.shaderSource(r,e),a.compileShader(r),!a.getShaderParameter(r,a.COMPILE_STATUS)){const o=a.getShaderInfoLog(r);throw a.deleteShader(r),new Error(`Shader compile failed: ${o??"unknown error"}`)}return r}function I(a,s,e){const r=a.createProgram(),o=O(a,a.VERTEX_SHADER,s),l=O(a,a.FRAGMENT_SHADER,e);if(a.attachShader(r,o),a.attachShader(r,l),a.linkProgram(r),a.deleteShader(o),a.deleteShader(l),!a.getProgramParameter(r,a.LINK_STATUS))throw new Error(`Program link failed: ${a.getProgramInfoLog(r)??"unknown error"}`);return r}const E=9;class _e{constructor(s){this.canvas=s;const e=s.getContext("webgl2",{antialias:!0,premultipliedAlpha:!0,alpha:!0});if(!e)throw new Error("WebGL2 unavailable");this.gl=e,this.scope=I(e,he,pe),this.blipProgram=I(e,ge,xe),this.scopeVao=e.createVertexArray(),e.bindVertexArray(this.scopeVao);const r=e.createBuffer();e.bindBuffer(e.ARRAY_BUFFER,r),e.bufferData(e.ARRAY_BUFFER,new Float32Array([-1,-1,3,-1,-1,3]),e.STATIC_DRAW);const o=e.getAttribLocation(this.scope,"a_position");e.enableVertexAttribArray(o),e.vertexAttribPointer(o,2,e.FLOAT,!1,0,0),this.blipVao=e.createVertexArray(),e.bindVertexArray(this.blipVao),this.blipBuffer=e.createBuffer(),e.bindBuffer(e.ARRAY_BUFFER,this.blipBuffer);const l=E*4,n=(d,f,u)=>{const g=e.getAttribLocation(this.blipProgram,d);g<0||(e.enableVertexAttribArray(g),e.vertexAttribPointer(g,f,e.FLOAT,!1,l,u*4))};n("a_position",2,0),n("a_size",1,2),n("a_color",3,3),n("a_intensity",1,6),n("a_bearing",1,7),n("a_highlight",1,8),e.bindVertexArray(null);const h=(d,f)=>Object.fromEntries(f.map(u=>[u,e.getUniformLocation(d,u)]));this.scopeUniforms=h(this.scope,["u_resolution","u_sweep","u_motion","u_rings","u_ringCount","u_background","u_ring","u_sweepColor"]),this.blipUniforms=h(this.blipProgram,["u_pixelRatio","u_sweep","u_motion"]),e.enable(e.BLEND),e.blendFunc(e.ONE,e.ONE_MINUS_SRC_ALPHA)}canvas;gl;scope;blipProgram;scopeVao;blipVao;blipBuffer;scopeUniforms;blipUniforms;blipCount=0;rings=[];frame=0;motion=!0;pixelRatio=1;disposed=!1;setBlips(s,e){const r=new Float32Array(s.length*E);s.forEach((l,n)=>{const h=n*E,[d,f,u]=C[l.band];r.set([l.x,l.y,l.size,d,f,u,l.intensity,l.bearing,l.id===e?1:0],h)});const o=this.gl;o.bindBuffer(o.ARRAY_BUFFER,this.blipBuffer),o.bufferData(o.ARRAY_BUFFER,r,o.DYNAMIC_DRAW),this.blipCount=s.length,this.motion||this.draw(0)}setRings(s){this.rings=s.slice(0,6),this.motion||this.draw(0)}resize(s,e){this.pixelRatio=e;const r=Math.max(1,Math.round(s*e));(this.canvas.width!==r||this.canvas.height!==r)&&(this.canvas.width=r,this.canvas.height=r),this.motion||this.draw(0)}start(s){if(this.motion=s,cancelAnimationFrame(this.frame),!s){this.draw(0);return}const e=r=>{this.disposed||(this.draw(ce(r)),this.frame=requestAnimationFrame(e))};this.frame=requestAnimationFrame(e)}draw(s){const e=this.gl;if(e.isContextLost())return;const{width:r,height:o}=this.canvas;e.viewport(0,0,r,o),e.clearColor(0,0,0,0),e.clear(e.COLOR_BUFFER_BIT);const l=this.motion?1:0;e.useProgram(this.scope);const n=this.scopeUniforms;e.uniform2f(n.u_resolution??null,r,o),e.uniform1f(n.u_sweep??null,s),e.uniform1f(n.u_motion??null,l);const h=new Float32Array(6);if(h.set(this.rings),e.uniform1fv(n.u_rings??null,h),e.uniform1i(n.u_ringCount??null,this.rings.length),e.uniform3fv(n.u_background??null,k.background),e.uniform3fv(n.u_ring??null,k.ring),e.uniform3fv(n.u_sweepColor??null,k.sweep),e.bindVertexArray(this.scopeVao),e.drawArrays(e.TRIANGLES,0,3),this.blipCount>0){e.useProgram(this.blipProgram);const d=this.blipUniforms;e.uniform1f(d.u_pixelRatio??null,this.pixelRatio),e.uniform1f(d.u_sweep??null,s),e.uniform1f(d.u_motion??null,l),e.bindVertexArray(this.blipVao),e.drawArrays(e.POINTS,0,this.blipCount)}e.bindVertexArray(null)}dispose(){this.disposed=!0,cancelAnimationFrame(this.frame);const s=this.gl;s.deleteProgram(this.scope),s.deleteProgram(this.blipProgram),s.deleteBuffer(this.blipBuffer),s.deleteVertexArray(this.scopeVao),s.deleteVertexArray(this.blipVao)}}function be({matches:a,maxAgeMinutes:s=G,trackIds:e,onOpen:r,forceFallback:o,className:l}){const n=K(),[h,d]=m.useState(!1),f=!o&&!h&&ve(),[u,g]=m.useState(null),b=m.useMemo(()=>de(a,{maxAgeMinutes:s,trackIds:e}),[a,s,e]),x=m.useMemo(()=>ue(s),[s]),v=b.find(c=>c.id===u)??null,w=m.useMemo(()=>[...b].reverse(),[b]);return t.jsx("div",{className:z("relative",l),children:t.jsxs("div",{role:"group","aria-label":j(y.radar.canvasLabel,{n:b.length}),className:"relative aspect-square w-full rounded-full",onMouseLeave:()=>{g(null)},children:[f?t.jsx(we,{blips:b,rings:x.map(c=>c.radius),highlightId:u,motion:!n,onFail:()=>{d(!0)}}):t.jsx(Ae,{blips:b,rings:x.map(c=>c.radius),highlightId:u,motion:!n}),x.map(c=>t.jsx("span",{"aria-hidden":!0,className:"pointer-events-none absolute text-[11px] leading-none text-[#7d838b] figure",style:{left:"50%",top:`${(1-c.radius)*50}%`,transform:"translate(5px, 4px)"},children:c.label},c.ageMinutes)),w.map(c=>{const R=$(c.x,c.y);return t.jsx("button",{type:"button","aria-label":j(y.radar.blipLabel,{title:c.match.title,company:c.match.companyName??"",fit:c.match.fitScore===null||c.match.fitScore===void 0?"–":Math.round(c.match.fitScore),age:P(c.match.ageMinutes)}),"data-band":c.band,className:"absolute size-7 -translate-x-1/2 -translate-y-1/2 rounded-full focus-visible:outline-2 focus-visible:outline-offset-0 focus-visible:outline-[#6fd3a4]",style:{left:`${R.left}%`,top:`${R.top}%`},onMouseEnter:()=>{g(c.id)},onFocus:()=>{g(c.id)},onBlur:()=>{g(i=>i===c.id?null:i)},onClick:()=>{r(c.id)}},c.id)}),v&&t.jsx(ye,{blip:v})]})})}function ye({blip:a}){const s=$(a.x,a.y),e=s.left>55,r=s.top<30;return t.jsxs("div",{"aria-hidden":!0,className:"pointer-events-none absolute z-10 w-56 rounded-md border border-line-strong bg-surface p-3 text-sm shadow-[var(--shadow-overlay)]",style:{left:`${s.left}%`,top:`${s.top}%`,transform:`translate(${e?"calc(-100% - 14px)":"14px"}, ${r?"8px":"calc(-100% - 8px)"})`},children:[t.jsx("p",{className:"font-medium text-ink",children:a.match.title}),t.jsx("p",{className:"text-ink-2",children:a.match.companyName}),t.jsxs("p",{className:"mt-1 flex items-center gap-2 text-ink-3 figure",children:[t.jsx("span",{"aria-hidden":!0,className:"size-2 rounded-full",style:{background:q(C[a.band])}}),y.bands[a.band],a.match.fitScore!==null&&a.match.fitScore!==void 0&&t.jsx("span",{children:j(y.matches.fit,{n:Math.round(a.match.fitScore)})}),t.jsx("span",{children:P(a.match.ageMinutes)})]})]})}function we({blips:a,rings:s,highlightId:e,motion:r,onFail:o}){const l=m.useRef(null),n=m.useRef(null),h=m.useRef(o);m.useEffect(()=>{h.current=o},[o]);const d=m.useRef({blips:a,rings:s,highlightId:e,motion:r});return m.useEffect(()=>{const f=l.current;if(!f)return;let u;try{u=new _e(f)}catch(v){console.warn("[radar] WebGL2 renderer failed, using SVG",v),h.current();return}n.current=u;const g=d.current;u.setRings(g.rings),u.setBlips(g.blips,g.highlightId),u.start(g.motion);const b=new ResizeObserver(([v])=>{v&&u.resize(v.contentRect.width,Math.min(window.devicePixelRatio||1,2))});b.observe(f);const x=v=>{v.preventDefault(),h.current()};return f.addEventListener("webglcontextlost",x),()=>{b.disconnect(),f.removeEventListener("webglcontextlost",x),u.dispose(),n.current=null}},[]),m.useEffect(()=>{n.current?.setRings(s)},[s]),m.useEffect(()=>{n.current?.setBlips(a,e)},[a,e]),m.useEffect(()=>{n.current?.start(r)},[r]),t.jsx("canvas",{ref:l,"aria-hidden":!0,className:"absolute inset-0 size-full"})}function Ae({blips:a,rings:s,highlightId:e,motion:r=!1}){return t.jsxs("svg",{viewBox:"-1 -1 2 2","aria-hidden":!0,className:"absolute inset-0 size-full","data-testid":"radar-svg",children:[t.jsx(fe,{rings:s,motion:r,idPrefix:"radar"}),a.map(o=>{const l=q(C[o.band]),n=o.size/2*.0042,h=o.id===e;return t.jsxs("g",{transform:`translate(${o.x} ${-o.y})`,"data-blip":o.id,children:[t.jsxs("g",{className:r?"scope-afterglow":void 0,style:r?me(o.bearing):void 0,children:[t.jsx("circle",{r:n*1.9,fill:l,opacity:o.intensity*.14}),t.jsx("circle",{r:h?n*1.3:n,fill:l,opacity:.5+.5*o.intensity})]}),h&&t.jsx("circle",{r:n*2.4,fill:"none",stroke:"#fff",strokeOpacity:"0.85",strokeWidth:"0.005"})]},o.id)})]})}const p=y.radar;function Me(){const a=Y(),[s,e]=X(),r=s.get("track")??void 0,o=le(),l=m.useMemo(()=>o.data?.tracks??[],[o.data]),n=m.useMemo(()=>l.map(i=>i.id),[l]),h=(o.data?.preferences.maxPostingAgeDays??21)*1440||G,d=B({queryKey:T.matches.radar(r),queryFn:({signal:i})=>M.list({trackId:r,limit:100},null,i),refetchInterval:6e4}),f=B({queryKey:T.matches.stats,queryFn:({signal:i})=>M.stats(i),refetchInterval:6e4}),{refetch:u}=d,{refetch:g}=f,b=oe(m.useCallback(()=>Promise.all([u(),g()]),[u,g]),!Q("(min-width: 48rem)")),x=m.useMemo(()=>d.data?.items??[],[d.data]),v=m.useMemo(()=>x.filter(i=>i.band==="HOT").sort((i,_)=>_.priority-i.priority).slice(0,6),[x]),w=J("radar"),c=m.useMemo(()=>{if(w===null)return p.sinceFirst;if(!d.data)return p.lede;const i=Date.now(),_=x.filter(W=>i-W.ageMinutes*6e4>w).length,H=Z(new Date(w).toISOString());return _===0?p.sinceLastNone:j(_===1?p.sinceLastOne:p.sinceLast,{n:_,ago:H})},[w,x,d.data]),R=Math.max(1,...N.map(i=>f.data?.perBand[i]??0));return t.jsxs(ie,{title:p.title,kicker:p.kicker,lede:t.jsx("span",{className:"mask-reveal inline-block",children:c}),wide:!0,children:[t.jsx(ne,{pull:b}),l.length>1&&t.jsx(ee,{label:p.trackFilter,value:r??"",options:[{id:"",name:p.allTracks},...l.map(i=>({id:i.id,name:i.name}))],onChange:i=>{const _=new URLSearchParams(s);i?_.set("track",i):_.delete("track"),e(_,{replace:!0})}}),t.jsxs("div",{className:"grid gap-8 lg:grid-cols-[minmax(0,1fr)_22rem]",children:[t.jsx("div",{className:"flex flex-col items-center gap-4",children:d.isPending?t.jsx(S,{className:"aspect-square w-full max-w-[640px] rounded-full"}):d.isError?t.jsx(te,{error:d.error,onRetry:()=>{d.refetch()}}):t.jsxs(t.Fragment,{children:[t.jsx(be,{className:"w-full max-w-[640px]",matches:x,maxAgeMinutes:h,trackIds:r?void 0:n,onOpen:i=>{a(`/postings/${i}`)}}),t.jsx("ul",{className:"flex flex-wrap justify-center gap-x-5 gap-y-1","aria-label":"Legend",children:N.map(i=>t.jsx("li",{children:t.jsx(V,{band:i})},i))}),x.length===0&&t.jsx(re,{icon:"radar",title:p.emptyTitle,body:p.emptyBody,action:t.jsx(F,{to:"/settings#preferences",size:"sm",children:p.emptyAction}),className:"w-full"})]})}),t.jsxs("aside",{className:"flex flex-col gap-6",children:[t.jsxs(U,{className:"p-5",children:[t.jsxs("div",{className:"mb-4 flex items-baseline justify-between",children:[t.jsx("h2",{className:"text-lg font-semibold",children:p.byBand}),f.data&&t.jsx("span",{className:"figure text-xs text-ink-3",children:j(p.newHotToday,{n:f.data.newHotToday})})]}),f.isPending?t.jsx("div",{className:"flex flex-col gap-3",children:N.map(i=>t.jsx(S,{className:"h-6"},i))}):t.jsx("dl",{className:"flex flex-col gap-3",children:N.map(i=>{const _=f.data?.perBand[i]??0;return t.jsxs("div",{className:"grid grid-cols-[6rem_1fr_2.5rem] items-center gap-3",title:y.bandHints[i],children:[t.jsx("dt",{children:t.jsx(L,{to:`/matches?band=${i}`,className:"hover:underline",children:t.jsx(V,{band:i})})}),t.jsx("div",{"aria-hidden":!0,className:"h-1.5 rounded-full bg-raised",children:t.jsx("div",{className:"h-full rounded-full",style:{width:`${_/R*100}%`,background:D[i]}})}),t.jsx("dd",{className:"mask-reveal mask-reveal-late figure text-right text-lg font-semibold",children:_})]},i)})})]}),t.jsxs(U,{className:"flex flex-col",children:[t.jsx("h2",{className:"px-5 pt-5 pb-3 text-lg font-semibold",children:p.hotList}),d.isPending?t.jsxs("div",{className:"flex flex-col gap-3 px-5 pb-5",children:[t.jsx(S,{className:"h-12"}),t.jsx(S,{className:"h-12"})]}):v.length===0?t.jsx("p",{className:"px-5 pb-5 text-ink-2",children:p.hotListEmpty}):t.jsx("ul",{className:"divide-y divide-line border-t border-line",children:v.map(i=>t.jsx("li",{children:t.jsxs(L,{to:`/postings/${i.postingId}`,className:"flex items-center gap-3 px-5 py-3 hover:bg-raised",children:[t.jsx(ae,{fit:i.fitScore}),t.jsxs("span",{className:"min-w-0 flex-1",children:[t.jsx("span",{className:"block truncate font-medium text-ink",children:i.title}),t.jsxs("span",{className:"block truncate text-sm text-ink-2",children:[i.companyName," ",t.jsx("span",{className:"figure text-xs text-ink-3",children:P(i.ageMinutes)})]})]})]})},i.postingId))}),t.jsx("div",{className:"border-t border-line p-3",children:t.jsx(F,{to:"/matches?band=HOT",variant:"ghost",size:"sm",className:"w-full",children:p.openMatches})})]})]})]})]})}export{Me as RadarPage};
//# sourceMappingURL=RadarPage-lSGosUMF.js.map
