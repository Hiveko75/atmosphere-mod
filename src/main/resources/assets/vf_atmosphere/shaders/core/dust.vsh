#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform StormView {
    mat4 projection;
    mat4 viewRotation;
    vec4 originAndTime;
    vec4 dustColor;
};
layout(std140) uniform StormGrains { ivec4 grains[1024]; };
#ifdef GPU_PATH
layout(std140) uniform StormGrid { uvec4 cells[1024]; };
bool solid(ivec3 pos) {
    if (any(lessThan(pos,ivec3(0))) || any(greaterThanEqual(pos,ivec3(32768,16384,32768)))) return true;
    ivec3 cell = pos >> 10;
    int index = cell.x + 32*cell.z + 1024*cell.y;
    ivec3 sub = (pos >> 9) & ivec3(1);
    int bit = (index & 3)*8 + sub.x + 2*sub.z + 4*sub.y;
    return ((cells[index >> 4][(index >> 2) & 3] >> bit) & 1u) != 0u;
}
#endif
layout(location=0) out vec4 grainColor;
void main(){
    int id = gl_InstanceIndex*2;
    ivec4 a = grains[id], b = grains[id+1];
    int age = abs(a.w);
    ivec3 prev = a.xyz, curr = b.xyz;
    int opacity = b.w;
#ifdef GPU_PATH
    ivec3 velocity = b.xyz;
    curr = a.xyz;
    int hit = 0;
    for(int i=0;i<age;i++){
        prev = curr;
        if(hit==0 && solid(curr+ivec3(velocity.x,0,velocity.z))){
            hit = i+1;
            velocity = ivec3(0,-18,0);
        }
        curr.xz += velocity.xz;
        velocity.y = max(-274,velocity.y-(hit>0?22:(a.w<0?11:2)));
        if(solid(curr+ivec3(0,velocity.y,0)))
            velocity.y = (a.w<0 && hit==0 && velocity.y<0)?-velocity.y/2:0;
        curr.y += velocity.y;
    }
    if(hit>0)opacity = max(0,12-age+hit)*b.w/12;
#endif
    float t = originAndTime.w;
    vec3 local = mix(vec3(prev),vec3(curr),t)/1024.0;
    vec3 rel = local+originAndTime.xyz;
    float distanceFromEye = length(rel);
    float life = float(age-1)+t;
    float fade = smoothstep(0.0,4.0,life)*(1.0-smoothstep(23.0,32.0,life));
    fade *= smoothstep(0.45,1.4,distanceFromEye)*(1.0-smoothstep(11.0,15.5,distanceFromEye));
    vec4 eye = viewRotation * vec4(rel,1.0);
    vec2 corner = vec2(gl_VertexIndex & 1, (gl_VertexIndex >> 1) & 1)*2.0-1.0;
    eye.xy += corner*(0.012+float(b.w)*0.00006);
    gl_Position = projection*eye;
    grainColor = vec4(dustColor.rgb*(0.70+float(b.w)*0.003),float(opacity)*0.009*fade);
}
