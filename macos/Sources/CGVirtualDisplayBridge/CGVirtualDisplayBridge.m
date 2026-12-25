#import "CGVirtualDisplayBridge.h"
#import <objc/runtime.h>
#import <objc/message.h>

@interface CGVirtualDisplayDescriptor : NSObject
@property (nonatomic, strong) dispatch_queue_t queue;
@property (nonatomic, strong) NSString *name;
@property (nonatomic) CGSize sizeInMillimeters;
@property (nonatomic) uint32_t maxPixelsWide;
@property (nonatomic) uint32_t maxPixelsHigh;
@property (nonatomic) CGPoint redPrimary;
@property (nonatomic) CGPoint greenPrimary;
@property (nonatomic) CGPoint bluePrimary;
@property (nonatomic) CGPoint whitePoint;
@property (nonatomic) uint32_t vendorID;
@property (nonatomic) uint32_t productID;
@property (nonatomic) uint32_t serialNum;
@property (nonatomic, copy, nullable) void (^terminationHandler)(id, id);
@end

@interface CGVirtualDisplayMode : NSObject
- (instancetype)initWithWidth:(NSUInteger)width height:(NSUInteger)height refreshRate:(double)refreshRate;
@end

@interface CGVirtualDisplaySettings : NSObject
@property (nonatomic) unsigned int hiDPI;
@property (nonatomic, copy) NSArray<CGVirtualDisplayMode *> *modes;
@end

@interface CGVirtualDisplay : NSObject
@property (nonatomic, readonly) CGDirectDisplayID displayID;
- (nullable instancetype)initWithDescriptor:(CGVirtualDisplayDescriptor *)descriptor;
- (BOOL)applySettings:(CGVirtualDisplaySettings *)settings;
@end

@interface EkoVirtualDisplayHandle ()
@property (nonatomic, strong, nullable) id virtualDisplay;
@property (nonatomic, readwrite) CGDirectDisplayID displayID;
@property (nonatomic, readwrite) NSUInteger width;
@property (nonatomic, readwrite) NSUInteger height;
@property (nonatomic, readwrite) BOOL isActive;
@end

@implementation EkoVirtualDisplayHandle

- (nullable instancetype)initWithWidth:(NSUInteger)width
                                height:(NSUInteger)height
                           refreshRate:(double)refreshRate
                                 hiDPI:(BOOL)hiDPI
                                  name:(NSString *)name {
    self = [super init];
    if (!self) return nil;

    Class descClass = NSClassFromString(@"CGVirtualDisplayDescriptor");
    Class modeClass = NSClassFromString(@"CGVirtualDisplayMode");
    Class settingsClass = NSClassFromString(@"CGVirtualDisplaySettings");
    Class displayClass = NSClassFromString(@"CGVirtualDisplay");
    if (!descClass || !modeClass || !settingsClass || !displayClass) {
        return nil;
    }

    CGVirtualDisplayDescriptor *desc = [[descClass alloc] init];
    desc.queue = dispatch_get_main_queue();
    desc.name = name ?: @"EkoBağ Pad 8";
    // Xiaomi Pad 8 exact 3:2 physical aspect (~11.2" display in mm)
    desc.sizeInMillimeters = CGSizeMake(236.0, 157.5);
    desc.maxPixelsWide = (uint32_t)(hiDPI ? width * 2 : width);
    desc.maxPixelsHigh = (uint32_t)(hiDPI ? height * 2 : height);
    desc.redPrimary = CGPointMake(0.680, 0.320);
    desc.greenPrimary = CGPointMake(0.265, 0.690);
    desc.bluePrimary = CGPointMake(0.150, 0.060);
    desc.whitePoint = CGPointMake(0.3127, 0.3290);
    desc.vendorID = 0x1EBA;
    desc.productID = 0x0008;
    desc.serialNum = 0x20261225;

    CGVirtualDisplay *display = [[displayClass alloc] initWithDescriptor:desc];
    if (!display) {
        return nil;
    }

    CGVirtualDisplaySettings *settings = [[settingsClass alloc] init];
    settings.hiDPI = hiDPI ? 1 : 0;

    NSMutableArray *modes = [NSMutableArray array];
    CGVirtualDisplayMode *primary = [[modeClass alloc] initWithWidth:width height:height refreshRate:refreshRate];
    if (primary) [modes addObject:primary];
    if (refreshRate > 60.0) {
        CGVirtualDisplayMode *fallback60 = [[modeClass alloc] initWithWidth:width height:height refreshRate:60.0];
        if (fallback60) [modes addObject:fallback60];
    }
    // Exact 3:2 Xiaomi Pad 8 HiDPI/standard fallback modes
    CGVirtualDisplayMode *m1280 = [[modeClass alloc] initWithWidth:1280 height:854 refreshRate:120.0];
    if (m1280 && (width != 1280 || height != 854)) [modes addObject:m1280];
    CGVirtualDisplayMode *m1440 = [[modeClass alloc] initWithWidth:1440 height:960 refreshRate:60.0];
    if (m1440 && (width != 1440 || height != 960)) [modes addObject:m1440];
    CGVirtualDisplayMode *m1920 = [[modeClass alloc] initWithWidth:1920 height:1280 refreshRate:60.0];
    if (m1920 && (width != 1920 || height != 1280)) [modes addObject:m1920];
    settings.modes = modes;

    if (![display applySettings:settings]) {
        return nil;
    }

    _virtualDisplay = display;
    _displayID = display.displayID;
    _width = width;
    _height = height;
    _isActive = (_displayID != kCGNullDirectDisplay);
    return _isActive ? self : nil;
}

- (void)invalidate {
    _virtualDisplay = nil;
    _displayID = kCGNullDirectDisplay;
    _isActive = NO;
}

- (void)dealloc {
    [self invalidate];
}

@end
