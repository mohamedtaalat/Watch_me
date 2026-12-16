import 'package:flutter/material.dart';
import 'package:get/get.dart';

import 'pages/home_page.dart';

void main() => runApp(const WatchMeApp());

class WatchMeApp extends StatelessWidget {
  const WatchMeApp({super.key});

  @override
  Widget build(BuildContext context) {
    // Same Material 3 purple baseline as the Android app, light/dark follows the system.
    const seed = Color(0xFF6750A4);

    return GetMaterialApp(
      title: 'Watch me',
      debugShowCheckedModeBanner: false,
      themeMode: ThemeMode.system,
      theme: ThemeData(
        useMaterial3: true,
        colorScheme: ColorScheme.fromSeed(seedColor: seed),
      ),
      darkTheme: ThemeData(
        useMaterial3: true,
        colorScheme:
            ColorScheme.fromSeed(seedColor: seed, brightness: Brightness.dark),
      ),
      home: const HomePage(),
    );
  }
}
