"""blender -b -t 2 -P tools/render_chair.py -- studio"""
import bpy, math, sys
from mathutils import Vector
from pathlib import Path

args = sys.argv[sys.argv.index('--')+1:]
out = Path(args[0]).resolve()
out.mkdir(parents=True, exist_ok=True)
bpy.ops.wm.read_factory_settings(use_empty=True)
s = bpy.context.scene
s.render.engine = 'CYCLES'
s.cycles.samples = 12
s.cycles.max_bounces = 1
s.cycles.sample_clamp_indirect = 2.0
s.cycles.use_denoising = False
s.render.film_transparent = False
s.render.resolution_x = s.render.resolution_y = 1024
s.render.resolution_percentage = 100
s.render.image_settings.color_mode = 'RGB'
s.render.image_settings.file_format = 'JPEG'
s.render.use_persistent_data = True
s.world = bpy.data.worlds.new('Studio')
s.world.color = (.42,.39,.36)
s.view_settings.view_transform = 'AgX'
s.view_settings.look = 'AgX - Medium High Contrast'

def mat(name, c, rough, scale):
    m=bpy.data.materials.new(name)
    m.use_nodes=True
    nodes=m.node_tree.nodes
    shader=nodes.get('Principled BSDF')
    shader.inputs['Roughness'].default_value=rough
    n=nodes.new('ShaderNodeTexNoise')
    n.inputs['Scale'].default_value=scale
    n.inputs['Detail'].default_value=3
    ramp=nodes.new('ShaderNodeValToRGB')
    for item, value in zip(ramp.color_ramp.elements,[.50,1.45]):
        item.color=tuple(k*value for k in c)+(1,)
    m.node_tree.links.new(n.outputs['Fac'],ramp.inputs[0])
    m.node_tree.links.new(ramp.outputs[0],shader.inputs['Base Color'])
    bump=nodes.new('ShaderNodeBump')
    bump.inputs['Strength'].default_value=.32
    bump.inputs['Distance'].default_value=.002
    m.node_tree.links.new(n.outputs['Fac'],bump.inputs['Height'])
    m.node_tree.links.new(bump.outputs[0],shader.inputs['Normal'])
    return m

wood=mat('Walnut',(.20,.075,.025),.38,9)
cloth=mat('Cinnamon',(.48,.135,.041),.83,135)
brass=mat('Brass',(.55,.31,.08),.28,5)
brass.node_tree.nodes['Principled BSDF'].inputs['Metallic'].default_value=.86

def pad(loc,size,r,material,tilt=0):
    bpy.ops.mesh.primitive_cube_add(size=1,location=loc)
    obj=bpy.context.object
    obj.dimensions=size
    bpy.ops.object.transform_apply(location=False,rotation=False,scale=True)
    bevel=obj.modifiers.new('Rounded edges','BEVEL')
    bevel.width=r
    bevel.segments=6
    obj.modifiers.new('Normals','WEIGHTED_NORMAL')
    obj.rotation_euler.x=math.radians(tilt)
    obj.data.materials.append(material)
    return obj

def rod(a,b,r1,r2):
    v=Vector(b)-Vector(a)
    bpy.ops.mesh.primitive_cone_add(vertices=32,radius1=r1,radius2=r2,depth=v.length,location=(Vector(a)+Vector(b))/2)
    ob=bpy.context.object
    ob.rotation_euler=v.to_track_quat('Z','Y').to_euler()
    bevel=ob.modifiers.new('Rounded ends','BEVEL')
    bevel.width=.005
    bevel.segments=3
    ob.modifiers.new('Normals','WEIGHTED_NORMAL')
    ob.data.materials.append(wood)

pad((0,0,.30),(.75,.70,.062),.026,wood,-5)
pad((0,-.045,.406),(.728,.692,.19),.092,cloth,-5)
pad((0,.29,.648),(.734,.19,.49),.094,cloth,-15)
for side in (-1,1):
    x=side*.386
    rod((x*1.09,-.325,.015),(x,-.235,.598),.019,.034)
    rod((x*1.09,.369,.015),(x,.206,.597),.019,.034)
    pad((x,.0,.608),(.082,.752,.058),.028,wood,4)
    pad((x,.0,.30),(.048,.681,.073),.02,wood,-5)
    for y in (-.236,.206):
        bpy.ops.mesh.primitive_uv_sphere_add(segments=16,ring_count=8,radius=.01,location=(side*.425,y,.301-y*.086))
        bpy.context.object.data.materials.append(brass)
for z in (.521,.746):
    pad((0,.397+(z-.649)*.268,z),(.73,.048,.074),.022,wood,-15)
for x in (-.319,.319):
    rod((x,.294,.284),(x,.453,.78),.025,.022)

def aim(obj):
    obj.rotation_euler=(Vector((0,0,.455))-obj.location).to_track_quat('-Z','Y').to_euler()
for pos,power,size in [((-2,-2,3.5),235,2.3),((2,-1,2),55,2),((0,2,3),150,1.8)]:
    bpy.ops.object.light_add(type='AREA',location=pos)
    lamp=bpy.context.object
    lamp.data.energy=power
    lamp.data.size=size
    aim(lamp)
bpy.ops.object.camera_add()
cam=s.camera=bpy.context.object
cam.data.type='ORTHO'
cam.data.ortho_scale=1.29

# Lock the studio camera and lights. Turn the assembled product around its own vertical axis.
parts = [o for o in s.objects if o.type == 'MESH']
root = bpy.data.objects.new("Turn", None)
s.collection.objects.link(root)
for obj in parts:
    obj.parent = root
bpy.ops.mesh.primitive_plane_add(size=200,location=(0,0,.015))
floor = bpy.context.object
ground = bpy.data.materials.new('Pearl')
ground.use_nodes=True
shader=ground.node_tree.nodes.get('Principled BSDF')
shader.inputs['Base Color'].default_value=(.81,.80,.77,1)
shader.inputs['Roughness'].default_value=.88
floor.data.materials.append(ground)
s.render.image_settings.quality=96
cam.data.ortho_scale=1.42
s.cycles.use_adaptive_sampling = True
for yaw, pitch in [(0,12),(90,12),(45,12),(180,12),(135,12),(270,12),(45,30),(225,12),(315,12)]:
    path=out/(f'{yaw:03d}.jpg' if pitch==12 else '045-high.jpg')
    if path.exists():continue
    root.rotation_euler.z=math.radians(yaw)
    a=math.radians(pitch)
    cam.location=(0,-4*math.cos(a),.455+4*math.sin(a))
    aim(cam)
    s.render.filepath=str(path)
    bpy.ops.render.render(write_still=True)
