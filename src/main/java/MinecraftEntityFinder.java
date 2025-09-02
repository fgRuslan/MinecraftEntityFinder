import org.jnbt.*;

import java.io.*;
import java.util.List;
import java.util.Scanner;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.JsonObject;

/**
 * Программа для поиска сущностей по имени в мире Minecraft 1.21.4.
 * Сканирует все чанки (включая непрогруженные) через файлы регионов (.mca).
 */
public class MinecraftEntityFinder {

    public static void main(String[] args) {
		String encoding = System.getProperty("console.encoding");
        if (encoding == null) {
            if (System.getProperty("os.name").toLowerCase().contains("windows")) {
                encoding = "CP866"; // Default encoding for Russian Windows console
            } else {
                encoding = "UTF-8";
            }
        }
		
        try (Scanner scanner = new Scanner(System.in, encoding)) {
            // Запрашиваем путь к папке мира
            System.out.print("Введите путь к папке мира Minecraft (например, C:\\Server\\world): ");
            String worldPath = scanner.nextLine().trim();

            // Запрашиваем имя сущности
            System.out.print("Введите имя сущности для поиска: ");
            String targetName = scanner.nextLine().trim();
			System.out.println("Ищем entity " + targetName);

            // Проверяем существование папки региона
            File regionFolder = new File(worldPath, "entities");
            if (!regionFolder.exists() || !regionFolder.isDirectory()) {
                System.out.println("Ошибка: Папка регионов не найдена по пути " + regionFolder.getAbsolutePath());
                return;
            }

            System.out.println("Начало сканирования регионов... Это может занять время.");

            // Получаем все файлы регионов (.mca)
            File[] regionFiles = regionFolder.listFiles((dir, name) -> name.endsWith(".mca"));
            if (regionFiles == null || regionFiles.length == 0) {
                System.out.println("Ошибка: Файлы регионов (.mca) не найдены.");
                return;
            }

            int foundCount = 0;

            // Проходим по каждому файлу региона
            for (File regionFile : regionFiles) {
                try (RegionFile region = new RegionFile(regionFile)) {
                    // Сканируем все чанки в регионе (32x32)
                    for (int x = 0; x < 32; x++) {
                        for (int z = 0; z < 32; z++) {
                            if (!region.hasChunk(x, z)) continue;

                            // Читаем данные чанка
                            try (InputStream chunkStream = region.getChunkDataInputStream(x, z)) {
                                if (chunkStream == null) continue;

                                // Парсим NBT-данные с помощью JNBT
                                try (NBTInputStream nbtInput = new NBTInputStream(chunkStream)) {
                                    Tag tag = nbtInput.readTag();
                                    if (!(tag instanceof CompoundTag)) continue;

                                    CompoundTag chunkTag = (CompoundTag) tag;
                                    // Проверяем наличие списка сущностей
                                    ListTag entitiesTag = (ListTag) chunkTag.getValue().get("Entities");
                                    if (entitiesTag == null || entitiesTag.getValue().isEmpty()) continue;

                                    // Проверяем каждую сущность
                                    List<?> entities = entitiesTag.getValue();
                                    for (Object entityObj : entities) {
                                        if (!(entityObj instanceof CompoundTag)) continue;
                                        CompoundTag entity = (CompoundTag) entityObj;

                                        String customName = null;

                                        if(entity.getValue().containsKey("CustomName"))
                                        {
                                            Tag tag1 = entity.getValue().get("CustomName");
                                            if(tag1 instanceof StringTag)
                                                customName = ((StringTag) entity.getValue().get("CustomName")).getValue();
                                            else if(tag1 instanceof CompoundTag) {
                                                CompoundTag compoundTag = (CompoundTag) tag1;
                                                Tag extraTag = compoundTag.getValue().get("extra");
                                                if (extraTag instanceof ListTag) {
                                                    ListTag extraListTag = (ListTag) extraTag;
                                                    if (!extraListTag.getValue().isEmpty() && extraListTag.getValue().get(0) instanceof StringTag) {
                                                        customName = ((StringTag) extraListTag.getValue().get(0)).getValue();
                                                    }
                                                }
                                            } else
                                                customName = null;
                                        }

                                        // Получаем CustomName
                                        /*String customName = entity.getValue().containsKey("CustomName")
                                                ? ((StringTag) entity.getValue().get("CustomName")).getValue()
                                                : null;*/
                                        if (customName == null || customName.isEmpty()) continue;

                                        // Разбираем JSON для CustomName
                                        boolean nameMatches = false;
                                        try {
                                            JsonElement jsonElement = JsonParser.parseString(customName);
                                            if (jsonElement.isJsonObject()) {
                                                JsonObject jsonObject = jsonElement.getAsJsonObject();
                                                if (jsonObject.has("text")) {
                                                    String text = jsonObject.get("text").getAsString();
                                                    System.out.println(text);
                                                    nameMatches = text.equalsIgnoreCase(targetName);
                                                }
                                                if(jsonObject.has("extra") && !nameMatches)
                                                {
                                                    String extra = jsonObject.get("extra").getAsString();
                                                    System.out.println(extra);
                                                    nameMatches = extra.equalsIgnoreCase(targetName);
                                                }
                                            } else {
                                                // Проверяем прямое совпадение
                                                nameMatches = customName.contains(targetName);//customName.equalsIgnoreCase(targetName);
                                                System.out.println(customName);
                                            }
                                        } catch (Exception jsonEx) {
                                            // Если JSON не распарсился, проверяем как строку
                                            nameMatches = customName.contains(targetName);
                                        }

                                        if (nameMatches) {
                                            // Извлекаем координаты
                                            ListTag posTag = (ListTag) entity.getValue().get("Pos");
                                            if (posTag == null || posTag.getValue().size() < 3) continue;

                                            double entityX = ((DoubleTag) posTag.getValue().get(0)).getValue();
                                            double entityY = ((DoubleTag) posTag.getValue().get(1)).getValue();
                                            double entityZ = ((DoubleTag) posTag.getValue().get(2)).getValue();

                                            // Выводим результат
                                            System.out.printf("Найдена сущность '%s' в регионе %s (чанк %d,%d) на координатах: X=%.2f, Y=%.2f, Z=%.2f%n",
                                                    targetName, regionFile.getName(), x, z, entityX, entityY, entityZ);
                                            foundCount++;
                                            return;
                                        }
                                    }
                                }
                            } catch (Exception e) {
                                System.out.printf("Ошибка при чтении чанка (%d,%d) в регионе %s: %s%n",
                                        x, z, regionFile.getName(), e.getMessage());
                                e.printStackTrace();
                            }
                        }
                    }
                } catch (IOException e) {
                    System.out.printf("Ошибка при чтении региона %s: %s%n", regionFile.getName(), e.getMessage());
                }
            }

            if (foundCount == 0) {
                System.out.println("Сущность с именем '" + targetName + "' не найдена.");
            } else {
                System.out.println("Поиск завершён. Найдено совпадений: " + foundCount);
            }

            System.out.println("Сканирование завершено.");
        }
    }

    /**
     * Класс для чтения файлов регионов (.mca).
     */
    static class RegionFile implements AutoCloseable {
        private final RandomAccessFile file;
        private final int[] offsets = new int[1024];

        public RegionFile(File path) throws IOException {
            this.file = new RandomAccessFile(path, "r");
            // Читаем заголовок региона (смещения чанков)
            file.seek(0);
            for (int i = 0; i < 1024; i++) {
                offsets[i] = file.readInt();
            }
        }

        /**
         * Проверяет, существует ли чанк в регионе.
         */
        public boolean hasChunk(int x, int z) {
            if (x < 0 || x >= 32 || z < 0 || z >= 32) return false;
            return offsets[x + z * 32] != 0;
        }

        /**
         * Возвращает поток данных для чанка.
         */
        public InputStream getChunkDataInputStream(int x, int z) throws IOException {
            if (!hasChunk(x, z)) return null;

            int offset = offsets[x + z * 32];
            if (offset == 0) return null;

            // Перемещаемся к данным чанка
            long sectorOffset = (offset >> 8) * 4096L;
            if (sectorOffset < 0 || sectorOffset > file.length()) {
                System.out.printf("Некорректное смещение чанка (%d,%d): %d%n", x, z, sectorOffset);
                return null;
            }

            file.seek(sectorOffset);
            int length = file.readInt(); // Длина данных
            if (length <= 0 || length > 1024 * 1024) {
                System.out.printf("Некорректная длина чанка (%d,%d): %d%n", x, z, length);
                return null;
            }

            byte compressionType = file.readByte(); // Тип сжатия
            byte[] data = new byte[length - 1];
            file.readFully(data);

            // Обрабатываем сжатие
            switch (compressionType) {
                case 1: // GZIP
                    return new GZIPInputStream(new ByteArrayInputStream(data));
                case 2: // Zlib
                    return new InflaterInputStream(new ByteArrayInputStream(data));
                case 3: // Без сжатия
                    return new ByteArrayInputStream(data);
                default:
                    System.out.printf("Неизвестный тип сжатия в чанке (%d,%d): %d%n", x, z, compressionType);
                    return null;
            }
        }

        @Override
        public void close() throws IOException {
            file.close();
        }
    }
}