package vf.atmosphere;

import java.nio.file.*;
import java.util.Arrays;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL33C.*;

/** Optional OpenGL 3.3 parity test. Uses LWJGL 3, GLFW and the compiled CPU test fixture. */
public final class CheckGpu {
    private static int bind(int program,String name,int unit,int bytes){
        int buf=glGenBuffers();
        glBindBuffer(GL_UNIFORM_BUFFER,buf);
        glBufferData(GL_UNIFORM_BUFFER,bytes,GL_DYNAMIC_DRAW);
        glUniformBlockBinding(program,glGetUniformBlockIndex(program,name),unit);
        glBindBufferBase(GL_UNIFORM_BUFFER,unit,buf);
        return buf;
    }
    public static void main(String[] args)throws Exception{
        if(!glfwInit())throw new IllegalStateException("GLFW init");
        glfwWindowHint(GLFW_VISIBLE,GLFW_FALSE);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR,3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR,3);
        glfwWindowHint(GLFW_OPENGL_PROFILE,GLFW_OPENGL_CORE_PROFILE);
        glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT,GLFW_TRUE);
        long win=glfwCreateWindow(64,64,"Atmosphere parity",0,0);
        if(win==0)throw new IllegalStateException("GL context");
        try{
            glfwMakeContextCurrent(win);
            org.lwjgl.opengl.GL.createCapabilities();
            System.out.println(glGetString(GL_RENDERER));
            String source=Files.readString(Path.of("src/main/resources/assets/vf_atmosphere/shaders/core/dust.vsh"))
                .replace("gl_InstanceIndex","gl_InstanceID").replace("gl_VertexIndex","gl_VertexID")
                .replace("#extension GL_ARB_separate_shader_objects : require",
                    "#define GPU_PATH\nflat out ivec4 first;\nflat out ivec4 last;")
                .replace("layout(location=0) out","out")
                .replace("float t = originAndTime.w;","first=ivec4(prev,a.w); last=ivec4(curr,opacity); float t = originAndTime.w;");
            int shader=glCreateShader(GL_VERTEX_SHADER);
            glShaderSource(shader,source);glCompileShader(shader);
            if(glGetShaderi(shader,GL_COMPILE_STATUS)==0)throw new AssertionError(glGetShaderInfoLog(shader));
            int program=glCreateProgram();glAttachShader(program,shader);
            glTransformFeedbackVaryings(program,new String[]{"first","last"},GL_INTERLEAVED_ATTRIBS);
            glLinkProgram(program);
            if(glGetProgrami(program,GL_LINK_STATUS)==0)throw new AssertionError(glGetProgramInfoLog(program));
            glUseProgram(program);glBindVertexArray(glGenVertexArrays());
            glEnable(GL_RASTERIZER_DISCARD);
            bind(program,"StormView",0,160);
            int grid=bind(program,"StormGrid",1,16384),seeds=bind(program,"StormGrains",2,16384);
            int output=glGenBuffers();
            glBindBuffer(GL_TRANSFORM_FEEDBACK_BUFFER,output);
            glBufferData(GL_TRANSFORM_FEEDBACK_BUFFER,16384,GL_STREAM_READ);
            glBindBufferBase(GL_TRANSFORM_FEEDBACK_BUFFER,0,output);
            var g=TestStorm.fixture();
            var a=new Storm();var b=new Storm();
            int[] packet=new int[4096],results=new int[4096];
            int checked=0;
            for(int t=0;t<100;t++){
                if(t%9==0)g.x++;
                if(t%7==0)g.put(32*11+1024*6+14,(37*t)&255);
                var gpu=a.step(g,Storm.Mode.GPU,1,1);
                var cpu=b.step(g,Storm.Mode.HYBRID,1,1);
                glBindBuffer(GL_UNIFORM_BUFFER,grid);glBufferSubData(GL_UNIFORM_BUFFER,0,gpu.cells());
                for(int start=0;start<gpu.count();start+=512){
                    int count=Math.min(gpu.count()-start,512);
                    System.arraycopy(gpu.grains(),start*8,packet,0,count*8);
                    glBindBuffer(GL_UNIFORM_BUFFER,seeds);glBufferSubData(GL_UNIFORM_BUFFER,0,packet);
                    glBeginTransformFeedback(GL_POINTS);
                    glDrawArraysInstanced(GL_POINTS,0,1,count);
                    glEndTransformFeedback();
                    glGetBufferSubData(GL_TRANSFORM_FEEDBACK_BUFFER,0,results);
                    if(glGetError()!=GL_NO_ERROR)throw new AssertionError("GL error");
                    int different=Arrays.mismatch(results,0,count*8,cpu.grains(),start*8,(start+count)*8);
                    if(different>=0)throw new AssertionError("Tick "+t+", grain "+(start+different/8)+", field "+different%8);
                    checked+=count;
                }
            }
            System.out.println("PASS "+checked+" exact GPU / hybrid endpoint and opacity comparisons");
        }finally{glfwDestroyWindow(win);glfwTerminate();}
    }
}
