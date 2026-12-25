import java.io.*;
import java.util.*;
import java.nio.file.*;
import java.util.jar.*;
import java.util.regex.*;
import java.util.zip.*;

/** Offline 26.4.1 build. Run java Build.java [ModrinthApp directory] [Fabric API jar]. */
public class Build {
    static Path out=Path.of("build"), classes=out.resolve("classes"), tests=out.resolve("tests");
    static StringJoiner cp=new StringJoiner(File.pathSeparator);
    static void run(List<String> cmd)throws Exception {
        if(new ProcessBuilder(cmd).inheritIO().start().waitFor()!=0) throw new IOException(cmd.getFirst()+" failed");
    }
    static void compile(String dir,Path dest)throws Exception{
        Files.createDirectories(dest);
        try(var stream=Files.walk(dest)){
            for(Path p:stream.filter(f->f.toString().endsWith(".class")).toList()) Files.delete(p);
        }
        var cmd=new ArrayList<>(List.of("javac","--release","25","-encoding","UTF-8","-proc:none","-cp",
            cp+File.pathSeparator+classes,"-d",dest.toString()));
        try(var src=Files.walk(Path.of(dir))){
            src.filter(p->p.toString().endsWith(".java")).map(Path::toString).sorted().forEach(cmd::add);
        }
        run(cmd);
    }
    public static void main(String[] args)throws Exception{
        var home=args.length>0?Path.of(args[0]):Path.of(System.getenv().getOrDefault("APPDATA",
            System.getProperty("user.home")+"/Library/Application Support"),"ModrinthApp");
        var meta=home.resolve("meta");
        String version="26.4.1-0.20.1";
        var dir=meta.resolve("versions").resolve(version);
        cp.add(dir.resolve(version+".jar").toString());
        var libs=Pattern.compile("\"name\"\\s*:\\s*\"([\\w.\\-]+):([\\w.\\-]+):([^:\"]+)\"")
            .matcher(Files.readString(dir.resolve(version+".json")));
        while(libs.find()){
            String name=libs.group(2),ver=libs.group(3);
            var lib=meta.resolve("libraries").resolve(libs.group(1).replace('.','/')).resolve(name)
                .resolve(ver).resolve(name+"-"+ver+".jar");
            if(Files.isRegularFile(lib))cp.add(lib.toString());
        }
        Path api;
        if(args.length>1) api=Path.of(args[1]);
        else try(var profiles=Files.list(home.resolve("profiles"))){
            api=profiles.map(p->p.resolve("mods/fabric-api-0.170.0+26.4.1.jar")).filter(Files::isRegularFile)
                .findFirst().orElseThrow(()->new IOException("Fabric API 0.170.0+26.4.1 not found"));
        }
        // Mod Menu's API is only needed to compile the Configure button; the mod runs without Mod Menu.
        try(var profiles=Files.list(home.resolve("profiles"))){
            Path menu=profiles.map(p->p.resolve("mods")).filter(Files::isDirectory).flatMap(mods->{
                try(var jars=Files.list(mods)){
                    return jars.filter(j->j.getFileName().toString().matches("modmenu-2[2-9]\\..*\\.jar")).toList().stream();
                }catch(IOException e){return java.util.stream.Stream.<Path>empty();}
            }).findFirst().orElseThrow(()->new IOException("Mod Menu 22 or newer (modmenu-22*.jar) not found in any profile"));
            cp.add(menu.toString());
        }
        Files.createDirectories(out);
        // Fabric Loader ships MixinExtras nested in its jar. Only its compile-time API is needed here;
        // the loader supplies it at runtime, so it is not included in the Atmosphere jar.
        Path loader=meta.resolve("libraries/net/fabricmc/fabric-loader/0.20.1/fabric-loader-0.20.1.jar");
        try(var zip=new ZipFile(loader.toFile())){
            var entry=zip.stream().filter(e->e.getName().startsWith("META-INF/jars/mixinextras-")&&e.getName().endsWith(".jar"))
                .findFirst().orElseThrow(()->new IOException("MixinExtras not found in "+loader));
            var jar=out.resolve(Path.of(entry.getName()).getFileName());
            try(var in=zip.getInputStream(entry)){Files.copy(in,jar,StandardCopyOption.REPLACE_EXISTING);}
            cp.add(jar.toString());
        }
        try(var zip=new ZipFile(api.toFile())){
            for(var entry:zip.stream().filter(e->e.getName().startsWith("META-INF/jars/")&&e.getName().endsWith(".jar")).toList()){
                var jar=out.resolve(Path.of(entry.getName()).getFileName());
                try(var in=zip.getInputStream(entry)){Files.copy(in,jar,StandardCopyOption.REPLACE_EXISTING);}
                cp.add(jar.toString());
            }
        }
        Files.writeString(out.resolve("classpath.txt"),cp.toString());
        compile("src/main/java",classes);
        compile("src/test/java",tests);
        run(List.of("java","-ea","-cp",tests+File.pathSeparator+classes+File.pathSeparator+cp,"vf.atmosphere.TestDust"));
        run(List.of("java","-ea","-cp",tests+File.pathSeparator+classes+File.pathSeparator+cp,"vf.atmosphere.TestEndVeil"));
        run(List.of("java","-ea","-cp",tests+File.pathSeparator+classes+File.pathSeparator+cp,"vf.atmosphere.TestHaze"));
        run(List.of("java","-ea","-cp",tests+File.pathSeparator+classes+File.pathSeparator+cp,"vf.atmosphere.TestSky"));
        run(List.of("java","-ea","-cp",tests+File.pathSeparator+classes+File.pathSeparator+cp,"vf.atmosphere.TestClouds"));
        Path jar=out.resolve("atmosphere-0.1.0+26.4.1.jar");
        try(var z=new JarOutputStream(Files.newOutputStream(jar))){
            for(Path root:List.of(classes,Path.of("src/main/resources")))try(var files=Files.walk(root)){
                for(var path:files.filter(Files::isRegularFile).sorted().toList()){
                    var entry=new JarEntry(root.relativize(path).toString().replace('\\','/'));
                    entry.setTime(1700000000000L);
                    z.putNextEntry(entry); Files.copy(path,z); z.closeEntry();
                }
            }
        }
        System.out.println(jar);
    }
}
