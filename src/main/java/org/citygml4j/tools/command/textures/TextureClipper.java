/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.textures;

import org.apache.commons.imaging.ImageFormat;
import org.apache.commons.imaging.ImageFormats;
import org.apache.commons.imaging.ImageInfo;
import org.apache.commons.imaging.Imaging;
import org.apache.commons.imaging.formats.tiff.TiffImageParser;
import org.apache.commons.imaging.formats.tiff.TiffImagingParameters;
import org.apache.commons.imaging.formats.tiff.constants.TiffConstants;
import org.citygml4j.core.model.appearance.*;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.deprecated.appearance.TextureAssociationReference;
import org.citygml4j.core.visitor.ObjectWalker;
import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.io.FileHelper;
import org.citygml4j.tools.io.FileNameGenerator;
import org.citygml4j.tools.io.InputFile;
import org.citygml4j.tools.io.OutputFile;
import org.citygml4j.tools.logging.Logger;
import org.citygml4j.tools.util.FeatureHelper;
import org.xmlobjects.copy.Copier;
import org.xmlobjects.copy.CopierBuilder;
import org.xmlobjects.gml.model.base.AbstractReference;
import org.xmlobjects.gml.model.basictypes.Code;
import org.xmlobjects.gml.model.geometry.Envelope;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.*;

public class TextureClipper {
    private final Logger log = Logger.getInstance();
    private final Path inputDir;
    private final Path outputDir;
    private final Map<Path, FileNameGenerator> generators;
    private final ClippingProcessor clippingProcessor = new ClippingProcessor();

    private boolean forceJpeg;
    private float jpegCompressionQuality;
    private boolean clampTextureCoordinates;
    private int textureVertexPrecision;
    private String textureDir;
    private String texturePrefix;
    private int textureBuckets;

    private Path targetFolder;

    private TextureClipper(Path inputDir, Path outputDir, Map<Path, FileNameGenerator> generators) {
        this.inputDir = inputDir;
        this.outputDir = outputDir;
        this.generators = generators;
    }

    public static TextureClipper of(InputFile inputFile, OutputFile outputFile, Map<Path, FileNameGenerator> generators) {
        Path inputDir = inputFile.getFile().getParent();
        return new TextureClipper(inputDir,
                outputFile.isTemporary() ? inputDir : outputFile.getFile().getParent(),
                generators);
    }

    public TextureClipper forceJpeg(boolean forceJpeg) {
        this.forceJpeg = forceJpeg;
        return this;
    }

    public TextureClipper withJpegCompressionQuality(float jpegCompressionQuality) {
        this.jpegCompressionQuality = jpegCompressionQuality;
        return this;
    }

    public TextureClipper clampTextureCoordinates(boolean clampTextureCoordinates) {
        this.clampTextureCoordinates = clampTextureCoordinates;
        return this;
    }

    public TextureClipper withTextureVertexPrecision(int textureVertexPrecision) {
        this.textureVertexPrecision = textureVertexPrecision;
        return this;
    }

    public TextureClipper withTextureDir(String textureDir) {
        this.textureDir = textureDir;
        return this;
    }

    public TextureClipper withTexturePrefix(String texturePrefix) {
        this.texturePrefix = texturePrefix;
        return this;
    }

    public TextureClipper withTextureBuckets(int textureBuckets) {
        this.textureBuckets = textureBuckets;
        return this;
    }

    public void clipTextures(AbstractFeature feature) throws ExecutionException {
        try {
            targetFolder = outputDir.resolve(textureDir).normalize();
        } catch (InvalidPathException e) {
            throw new ExecutionException("Failed to create target texture folder " +
                    outputDir + File.separator + textureDir + ".", e);
        }

        clippingProcessor.process(feature);
    }

    public void report() {
        if (clippingProcessor.referenced > 0) {
            log.warn("Did not clip " + clippingProcessor.referenced + " texture(s) because they are used " +
                    "by reference.");
        }

        if (clippingProcessor.flattened > 0) {
            log.warn("Replaced transparent pixels with white in " + clippingProcessor.flattened +
                    " texture image(s) because JPEG does not support transparency.");
        }
    }

    private class ClippingProcessor extends ObjectWalker {
        private final Copier copier = CopierBuilder.newCopier();
        private final Map<String, String> copiedImages = new HashMap<>();
        private final Map<String, String> convertedImages = new HashMap<>();
        private final Set<String> skippedImages = new HashSet<>();
        private final Set<String> folders = new HashSet<>();
        private final Set<String> associationReferences = new HashSet<>();
        private final Set<String> previousReferences = new HashSet<>();
        private final Map<String, List<String>> globalClippedIds = new HashMap<>();
        private final Map<String, List<String>> clippedIds = new HashMap<>();

        private Appearance appearance;
        private Path currentSource;
        private BufferedImage currentImage;
        private int referenced;
        private int flattened;

        void process(AbstractFeature feature) {
            List<AbstractSurfaceDataProperty> references = collectReferences(feature);
            clippedIds.clear();
            feature.accept(this);
            references.forEach(this::expandReference);
            if (feature instanceof Appearance) {
                globalClippedIds.putAll(clippedIds);
            }
        }

        private List<AbstractSurfaceDataProperty> collectReferences(AbstractFeature feature) {
            List<AbstractSurfaceDataProperty> references = new ArrayList<>();
            feature.accept(new ObjectWalker() {
                @Override
                public void visit(Appearance appearance) {
                    if (appearance.isSetSurfaceData()) {
                        appearance.getSurfaceData().stream()
                                .filter(property -> !property.isSetInlineObject() && property.getHref() != null)
                                .forEach(references::add);
                    }

                    super.visit(appearance);
                }

                @Override
                public void visit(AbstractReference<?> reference) {
                    if (reference instanceof TextureAssociationReference && reference.getHref() != null) {
                        associationReferences.add(FeatureHelper.getIdFromReference(reference.getHref()));
                    }

                    super.visit(reference);
                }
            });

            return references;
        }

        private void expandReference(AbstractSurfaceDataProperty reference) {
            String id = FeatureHelper.getIdFromReference(reference.getHref());
            List<String> ids = clippedIds.getOrDefault(id, globalClippedIds.get(id));
            if (ids != null) {
                List<AbstractSurfaceDataProperty> surfaceData = reference.getParent(Appearance.class).getSurfaceData();
                ids.forEach(clippedId -> surfaceData.add(new AbstractSurfaceDataProperty("#" + clippedId)));
            } else {
                previousReferences.add(id);
            }
        }

        @Override
        public void visit(Appearance appearance) {
            this.appearance = appearance;
            super.visit(appearance);
        }

        @Override
        public void visit(ParameterizedTexture texture) {
            Path source = getSource(texture);
            if (source == null) {
                return;
            }

            boolean isReferenced = isReferenced(texture);
            if (isReferenced) {
                referenced++;
                log.debug("Did not clip " + FeatureHelper.getObjectSignature(texture) + ".");
            }

            List<ParameterizedTexture> clippedTextures = new ArrayList<>();
            Iterator<TextureAssociationProperty> iterator = texture.getTextureParameterizations().iterator();
            while (iterator.hasNext()) {
                TextureAssociationProperty property = iterator.next();
                AbstractTextureParameterization parameterization = getTextureParameterization(property);

                if (parameterization instanceof TexCoordList texCoordList) {
                    Envelope textureSpace = getTextureSpace(texCoordList, property, texture);
                    if (!isReferenced && isSubRegion(textureSpace)) {
                        BufferedImage image = getImage(source);
                        ClippedImage clippedImage = image != null ?
                                getClippedImage(textureSpace, image, property, texture) :
                                null;
                        if (clippedImage != null) {
                            adaptTextureCoordinates(texCoordList, image, clippedImage);
                            iterator.remove();
                            clippedTextures.add(createClippedTexture(texture, property,
                                    saveImage(clippedImage.image(), source)));
                        }
                    }
                } else if (parameterization instanceof TexCoordGen) {
                    log.warn("A TexCoordGen is used for target '" + getTarget(property) +
                            "' of " + FeatureHelper.getObjectSignature(texture) + ". " +
                            "Cannot clip the texture image.");
                }
            }

            String id = texture.getId();
            if (clippedTextures.isEmpty() || texture.isSetTextureParameterizations()) {
                if (!forceJpeg || !convertImage(source, texture)) {
                    copyImage(source, texture);
                }

                setTextureVertexPrecision(texture);
            } else {
                appearance.getSurfaceData().remove(texture.getParent(AbstractSurfaceDataProperty.class));
                if (id != null) {
                    clippedTextures.removeFirst().setId(id);
                }
            }

            if (id != null && !clippedTextures.isEmpty()) {
                clippedIds.put(id, clippedTextures.stream().map(ParameterizedTexture::getId).toList());
            }
        }

        @Override
        public void visit(GeoreferencedTexture texture) {
            Path source = getSource(texture);
            if (source != null && copyImage(source, texture)) {
                copyWorldFile(source, outputDir.resolve(texture.getImageURI()));
            }
        }

        private boolean isReferenced(ParameterizedTexture texture) {
            return (texture.hasDeprecatedProperties() && texture.getDeprecatedProperties().isSetTargets())
                    || previousReferences.contains(texture.getId())
                    || texture.getTextureParameterizations().stream()
                    .map(TextureAssociationProperty::getObject)
                    .anyMatch(association -> association != null
                            && associationReferences.contains(association.getId()));
        }

        private AbstractTextureParameterization getTextureParameterization(TextureAssociationProperty property) {
            return property.getObject() != null && property.getObject().getTextureParameterization() != null ?
                    property.getObject().getTextureParameterization().getObject() :
                    null;
        }

        private String getTarget(TextureAssociationProperty property) {
            GeometryReference target = property.getObject().getTarget();
            return target != null && target.getHref() != null ? target.getHref() : "unknown";
        }

        private ParameterizedTexture createClippedTexture(ParameterizedTexture texture, TextureAssociationProperty property, String imageURI) {
            ParameterizedTexture copy = copier.shallowCopy(texture);
            copy.setId(FeatureHelper.createId());
            copy.setImageURI(imageURI);
            copy.setTextureParameterizations(Collections.singletonList(property));
            updateMimeType(copy);
            appearance.getSurfaceData().add(new AbstractSurfaceDataProperty(copy));
            return copy;
        }

        private void updateMimeType(ParameterizedTexture texture) {
            if (texture.getMimeType() != null) {
                Code mimeType = new Code(getMimeType(texture.getImageURI()));
                mimeType.setCodeSpace(texture.getMimeType().getCodeSpace());
                texture.setMimeType(mimeType);
            }
        }

        private String getMimeType(String imageURI) {
            return switch (FileHelper.getFileExtension(imageURI)) {
                case "jpg" -> "image/jpeg";
                case "tif" -> "image/tiff";
                default -> "image/png";
            };
        }

        private Path getSource(AbstractTexture texture) {
            String imageURI = texture.getImageURI();
            if (imageURI == null
                    || imageURI.isEmpty()
                    || FileHelper.isURL(imageURI)
                    || skippedImages.contains(imageURI)) {
                return null;
            }

            Path source = FileHelper.resolve(inputDir, imageURI);
            if (source != null && (source.equals(currentSource)
                    || copiedImages.containsKey(source.toString())
                    || convertedImages.containsKey(source.toString())
                    || Files.isRegularFile(source))) {
                return source;
            }

            skippedImages.add(imageURI);
            log.warn("Failed to find texture image " + imageURI + ". Keeping the original location.");
            return null;
        }

        private BufferedImage getImage(Path source) {
            if (!source.equals(currentSource)) {
                currentSource = source;
                currentImage = null;
                if (!skippedImages.contains(source.toString())) {
                    try {
                        currentImage = readImage(source.toFile());
                    } catch (Exception e) {
                        skippedImages.add(source.toString());
                        log.error("Failed to read texture image at " + source + ". Cannot clip the image.", e);
                    }
                }
            }

            return currentImage;
        }

        private BufferedImage readImage(File source) throws Exception {
            ImageFormat format = Imaging.guessFormat(source);
            if (format == ImageFormats.JPEG && isCMYK(source)) {
                throw new IOException("The CMYK color space is not supported.");
            }

            BufferedImage image = null;
            if (format == ImageFormats.JPEG || format == ImageFormats.BMP) {
                try {
                    image = ImageIO.read(source);
                } catch (Exception e) {
                    //
                }

                return image != null ? image : Imaging.getBufferedImage(source);
            }

            try {
                image = Imaging.getBufferedImage(source);
            } catch (Exception e) {
                image = ImageIO.read(source);
            }

            if (image == null) {
                throw new IOException("Unsupported file format of texture image " + source + ".");
            }

            return image;
        }

        private boolean isCMYK(File source) {
            try {
                ImageInfo.ColorType colorType = Imaging.getImageInfo(source).getColorType();
                return colorType == ImageInfo.ColorType.CMYK || colorType == ImageInfo.ColorType.YCCK;
            } catch (Exception e) {
                return false;
            }
        }

        private Envelope getTextureSpace(TexCoordList texCoordList, TextureAssociationProperty property, ParameterizedTexture texture) {
            Envelope textureSpace = new Envelope();
            boolean reported = false;

            for (TextureCoordinates textureCoordinates : texCoordList.getTextureCoordinates()) {
                List<Double> coordinates = textureCoordinates.getValue();
                if (coordinates.size() % 2 != 0 || !coordinates.stream().allMatch(Double::isFinite)) {
                    log.warn("Texture coordinates for target '" + getTarget(property) + "' of " +
                            FeatureHelper.getObjectSignature(texture) + " are invalid. " +
                            "Cannot clip the texture image.");
                    return null;
                }

                for (int i = 0; i < coordinates.size(); i += 2) {
                    double s = round(coordinates.get(i));
                    double t = round(coordinates.get(i + 1));

                    if (s < 0 || s > 1 || t < 0 || t > 1) {
                        if (clampTextureCoordinates) {
                            s = clampTextureCoordinate(s);
                            t = clampTextureCoordinate(t);
                            coordinates.set(i, s);
                            coordinates.set(i + 1, t);

                            if (!reported) {
                                log.debug("Clamped texture coordinates to [0, 1] for target '" + getTarget(property) +
                                        "' of " + FeatureHelper.getObjectSignature(texture) + ".");
                                reported = true;
                            }
                        } else {
                            log.warn("Texture coordinates for target '" + getTarget(property) + "' of " +
                                    FeatureHelper.getObjectSignature(texture) + " are outside [0, 1]. " +
                                    "Cannot clip the texture image.");
                            return null;
                        }
                    }

                    textureSpace.include(s, t);
                }
            }

            if (!textureSpace.isValid()) {
                log.warn("Failed to calculate texture space region for target '" + getTarget(property) + "' of " +
                        FeatureHelper.getObjectSignature(texture) + ". Cannot clip the texture image.");
                return null;
            } else {
                return textureSpace;
            }
        }

        private boolean isSubRegion(Envelope textureSpace) {
            return textureSpace != null && (textureSpace.getSpan(1) != 1 || textureSpace.getSpan(2) != 1);
        }

        private ClippedImage getClippedImage(Envelope textureSpace, BufferedImage textureImage, TextureAssociationProperty property, ParameterizedTexture texture) {
            List<Double> coordinates = textureSpace.toCoordinateList3D();
            double x = Math.floor(textureImage.getWidth() * coordinates.get(0));
            double y = Math.ceil(textureImage.getHeight() * (1 - coordinates.get(1)));
            double width = Math.ceil(textureImage.getWidth() * coordinates.get(3)) - x;
            double height = y - Math.floor(textureImage.getHeight() * (1 - coordinates.get(4)));

            if (width <= 0 || height <= 0) {
                log.warn("Clipping texture image results in invalid bounds for target '" + getTarget(property) +
                        "' of " + FeatureHelper.getObjectSignature(texture) + ". Keeping the entire image.");
                return null;
            } else {
                return new ClippedImage(
                        textureImage.getSubimage((int) x, (int) y - (int) height, (int) width, (int) height),
                        x, y, width, height);
            }
        }

        private void adaptTextureCoordinates(TexCoordList texCoordList, BufferedImage textureImage, ClippedImage clippedImage) {
            for (TextureCoordinates textureCoordinates : texCoordList.getTextureCoordinates()) {
                List<Double> coordinates = textureCoordinates.getValue();
                for (int i = 0; i < coordinates.size(); i += 2) {
                    double s = textureImage.getWidth() * coordinates.get(i);
                    double t = textureImage.getHeight() * (1 - coordinates.get(i + 1));
                    s = (s - clippedImage.x()) / clippedImage.width();
                    t = (clippedImage.y() - t) / clippedImage.height();
                    coordinates.set(i, clampTextureCoordinate(round(s)));
                    coordinates.set(i + 1, clampTextureCoordinate(round(t)));
                }
            }
        }

        private void setTextureVertexPrecision(ParameterizedTexture texture) {
            for (TextureAssociationProperty property : texture.getTextureParameterizations()) {
                if (getTextureParameterization(property) instanceof TexCoordList texCoordList) {
                    for (TextureCoordinates textureCoordinates : texCoordList.getTextureCoordinates()) {
                        textureCoordinates.getValue().replaceAll(this::round);
                    }
                }
            }
        }

        private String saveImage(BufferedImage image, Path source) {
            try {
                ImageFormat sourceFormat = Imaging.guessFormat(source.toFile());
                Path target;
                if (!forceJpeg && sourceFormat == ImageFormats.TIFF) {
                    target = getTargetPath("tif");
                    TiffImagingParameters parameters = new TiffImagingParameters();
                    parameters.setCompression(TiffConstants.COMPRESSION_UNCOMPRESSED);
                    try (OutputStream stream = Files.newOutputStream(target)) {
                        new TiffImageParser().writeImage(image, stream, parameters);
                    }
                } else if (forceJpeg || sourceFormat == ImageFormats.JPEG) {
                    target = getTargetPath("jpg");
                    writeImage(removeAlpha(image), "jpg", target);
                } else {
                    target = getTargetPath("png");
                    writeImage(image, "png", target);
                }

                return FileHelper.relativize(outputDir, target);
            } catch (Exception e) {
                throw new RuntimeException("Failed to save texture image from " + source + ".", e);
            }
        }

        private void writeImage(BufferedImage image, String format, Path target) throws IOException {
            ImageWriter writer = ImageIO.getImageWritersByFormatName(format).next();
            try (ImageOutputStream stream = ImageIO.createImageOutputStream(target.toFile())) {
                ImageWriteParam parameters = writer.getDefaultWriteParam();
                if ("jpg".equals(format)) {
                    parameters.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                    parameters.setCompressionQuality(jpegCompressionQuality);
                }

                writer.setOutput(stream);
                writer.write(null, new IIOImage(image, null, null), parameters);
            } finally {
                writer.dispose();
            }
        }

        private BufferedImage removeAlpha(BufferedImage image) {
            if (!image.getColorModel().hasAlpha() && !(image.getColorModel() instanceof IndexColorModel)) {
                return image;
            }

            if (hasTransparentPixels(image)) {
                flattened++;
            }

            BufferedImage result = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = result.createGraphics();
            graphics.drawImage(image, 0, 0, Color.WHITE, null);
            graphics.dispose();
            return result;
        }

        private boolean hasTransparentPixels(BufferedImage image) {
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    if (image.getRGB(x, y) >>> 24 != 255) {
                        return true;
                    }
                }
            }

            return false;
        }

        private boolean convertImage(Path source, ParameterizedTexture texture) {
            String imageURI = convertedImages.get(source.toString());
            if (imageURI == null) {
                BufferedImage image = !isJpeg(source) ? getImage(source) : null;
                imageURI = image != null ? saveImage(image, source) : "";
                convertedImages.put(source.toString(), imageURI);
            }

            if (imageURI.isEmpty()) {
                return false;
            }

            texture.setImageURI(imageURI);
            updateMimeType(texture);
            return true;
        }

        private boolean isJpeg(Path source) {
            try {
                return Imaging.guessFormat(source.toFile()) == ImageFormats.JPEG;
            } catch (Exception e) {
                return false;
            }
        }

        private boolean copyImage(Path source, AbstractTexture texture) {
            String imageURI = copiedImages.get(source.toString());
            if (imageURI == null) {
                try {
                    Path target = getTargetPath(FileHelper.getFileExtension(source));
                    FileHelper.copy(source, target);
                    imageURI = FileHelper.relativize(outputDir, target);
                    copiedImages.put(source.toString(), imageURI);
                } catch (Exception e) {
                    log.error("Failed to copy texture image " + source + ".", e);
                    return false;
                }
            }

            texture.setImageURI(imageURI);
            return true;
        }

        private void copyWorldFile(Path source, Path target) {
            Path worldFile = FileHelper.findWorldFile(source);
            if (worldFile != null && copiedImages.put(worldFile.toString(), "") == null) {
                try {
                    FileHelper.copy(worldFile, target.resolveSibling(target.getFileName() + "w"));
                } catch (IOException e) {
                    log.error("Failed to copy world file " + worldFile + ".", e);
                }
            }
        }

        private Path getTargetPath(String extension) throws IOException {
            FileNameGenerator generator = generators.get(targetFolder);
            if (generator == null) {
                generator = FileNameGenerator.of(targetFolder, texturePrefix, textureBuckets).skipExisting();
                generators.put(targetFolder, generator);
            }

            Path target = generator.next(extension);
            if (folders.add(target.getParent().toString())) {
                Files.createDirectories(target.getParent());
            }

            return target;
        }

        private double clampTextureCoordinate(double coordinate) {
            return Math.clamp(coordinate, 0.0, 1.0);
        }

        private double round(double coordinate) {
            return Double.isFinite(coordinate) ?
                    BigDecimal.valueOf(coordinate)
                            .setScale(textureVertexPrecision, RoundingMode.HALF_UP)
                            .doubleValue() :
                    coordinate;
        }
    }

    private record ClippedImage(BufferedImage image, double x, double y, double width, double height) {
    }
}
