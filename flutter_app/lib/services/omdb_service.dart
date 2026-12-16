import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:http/http.dart' as http;

import '../models/movie.dart';

class OmdbException implements Exception {
  final String message;
  const OmdbException(this.message);

  @override
  String toString() => message;
}

/// Same API + key the Android app uses (https://www.omdbapi.com/).
class OmdbService {
  static const String _host = 'www.omdbapi.com';
  static const String _apiKey = '6eadd55f';

  /// Returns an empty list when OMDb says "Movie not found!".
  Future<List<MovieSummary>> searchMovies(String query) async {
    final json = await _get({'s': query});

    if (json['Response'] == 'True') {
      final list = (json['Search'] as List?) ?? const [];
      return list
          .whereType<Map<String, dynamic>>()
          .map(MovieSummary.fromJson)
          .toList();
    }
    if (json['Error'] == 'Movie not found!') return [];
    throw OmdbException((json['Error'] as String?) ?? 'Something went wrong');
  }

  Future<MovieDetails> getMovieById(String imdbId) async {
    final json = await _get({'i': imdbId});

    if (json['Response'] == 'True') return MovieDetails.fromJson(json);
    throw OmdbException((json['Error'] as String?) ?? 'Movie not found');
  }

  // OMDb answers HTTP 200 even for errors, so callers check `Response`.
  Future<Map<String, dynamic>> _get(Map<String, String> params) async {
    final uri = Uri.https(_host, '/', {...params, 'apikey': _apiKey});

    try {
      final response = await http.get(uri).timeout(const Duration(seconds: 25));
      if (response.statusCode != 200) {
        throw OmdbException('Server error (${response.statusCode})');
      }
      final decoded = jsonDecode(utf8.decode(response.bodyBytes));
      if (decoded is! Map<String, dynamic>) {
        throw const OmdbException('Something went wrong');
      }
      return decoded;
    } on OmdbException {
      rethrow;
    } on SocketException {
      throw const OmdbException('No internet connection');
    } on TimeoutException {
      throw const OmdbException('No internet connection');
    } on http.ClientException {
      throw const OmdbException('No internet connection');
    } on FormatException {
      throw const OmdbException('Something went wrong');
    }
  }
}
